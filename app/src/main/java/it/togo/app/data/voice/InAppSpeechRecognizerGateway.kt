package it.togo.app.data.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.content.ContextCompat
import it.togo.app.domain.voice.ConversationalVoiceGateway
import it.togo.app.domain.voice.ErrorCode
import it.togo.app.domain.voice.VoiceRecognitionGateway
import it.togo.app.domain.voice.VoiceRecognitionResult
import it.togo.app.domain.voice.VoiceRecognitionState
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong

/**
 * Astrazione testabile sopra [SpeechRecognizer] nativo Android.
 */
interface SpeechRecognizerHandle {
    fun setRecognitionListener(listener: RecognitionListener)
    fun startListening(recognizerIntent: Intent)
    fun stopListening()
    fun cancel()
    fun destroy()
}

private class AndroidSpeechRecognizerHandle(
    private val recognizer: SpeechRecognizer,
) : SpeechRecognizerHandle {
    override fun setRecognitionListener(listener: RecognitionListener) {
        recognizer.setRecognitionListener(listener)
    }

    override fun startListening(recognizerIntent: Intent) {
        recognizer.startListening(recognizerIntent)
    }

    override fun stopListening() {
        recognizer.stopListening()
    }

    override fun cancel() {
        recognizer.cancel()
    }

    override fun destroy() {
        recognizer.destroy()
    }
}

/**
 * Gateway conversazionale in-app basato su [SpeechRecognizer] Android con fallback
 * automatico a [AndroidVoiceRecognitionGateway] (`RecognizerIntent`) quando il servizio
 * in-app non è disponibile sul dispositivo.
 */
class InAppSpeechRecognizerGateway(
    context: Context,
    private val fallbackGateway: VoiceRecognitionGateway,
    private val isRecognitionAvailableFn: (Context) -> Boolean = { SpeechRecognizer.isRecognitionAvailable(it) },
    private val hasAudioPermissionFn: (Context) -> Boolean = { ctx ->
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    },
    private val recognizerFactory: (Context) -> SpeechRecognizerHandle = { ctx ->
        AndroidSpeechRecognizerHandle(SpeechRecognizer.createSpeechRecognizer(ctx))
    },
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
) : ConversationalVoiceGateway {

    private val appContext = context.applicationContext
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }
    private val scope = CoroutineScope(SupervisorJob() + mainDispatcher)
    private val sessionCounter = AtomicLong(0L)

    private val _state = MutableStateFlow<VoiceRecognitionState>(VoiceRecognitionState.Idle)
    override val state: StateFlow<VoiceRecognitionState> = _state.asStateFlow()

    private val _partialText = MutableStateFlow("")
    override val partialText: StateFlow<String> = _partialText.asStateFlow()

    private val _rmsLevel = MutableStateFlow(0f)
    override val rmsLevel: StateFlow<Float> = _rmsLevel.asStateFlow()

    private val _isUsingFallback = MutableStateFlow(false)
    override val isUsingFallback: StateFlow<Boolean> = _isUsingFallback.asStateFlow()

    private val _lastRecognitionResult = MutableStateFlow<VoiceRecognitionResult?>(null)
    override val lastRecognitionResult: StateFlow<VoiceRecognitionResult?> = _lastRecognitionResult.asStateFlow()

    private var recognizerHandle: SpeechRecognizerHandle? = null
    private var fallbackCollectorJob: Job? = null

    override suspend fun startListening() {
        startListeningWithAntiEcho(0L)
    }

    override suspend fun startListeningWithAntiEcho(antiEchoDelayMs: Long) {
        if (_state.value.isListening) return

        val currentSession = sessionCounter.incrementAndGet()
        _partialText.value = ""
        _rmsLevel.value = 0f
        _lastRecognitionResult.value = null

        if (!isRecognitionAvailableFn(appContext)) {
            startViaFallback(antiEchoDelayMs, currentSession)
            return
        }

        if (!hasAudioPermissionFn(appContext)) {
            val message = "Permesso microfono necessario per l'assistente vocale."
            _lastRecognitionResult.value = VoiceRecognitionResult.Error(ErrorCode.MISSING_PERMISSION, message)
            _state.value = VoiceRecognitionState.Error(ErrorCode.MISSING_PERMISSION, message)
            return
        }

        if (antiEchoDelayMs > 0L) {
            delay(antiEchoDelayMs)
            if (sessionCounter.get() != currentSession) return
        }

        withContext(mainDispatcher) {
            if (sessionCounter.get() != currentSession) return@withContext
            val handle = runCatching {
                recognizerHandle ?: recognizerFactory(appContext).also { recognizerHandle = it }
            }.getOrNull()

            if (handle == null) {
                startViaFallback(0L, currentSession)
                return@withContext
            }

            handle.setRecognitionListener(createListener(currentSession))
            _isUsingFallback.value = false
            _state.value = VoiceRecognitionState.Listening
            val started = runCatching {
                handle.startListening(createSpeechIntent())
            }.isSuccess

            if (!started) {
                val msg = "Servizio di riconoscimento non avviabile."
                _lastRecognitionResult.value = VoiceRecognitionResult.Error(ErrorCode.RECOGNIZER_ERROR, msg)
                _state.value = VoiceRecognitionState.Error(ErrorCode.RECOGNIZER_ERROR, msg)
            }
        }
    }

    override fun stopListening() {
        sessionCounter.incrementAndGet()
        if (_isUsingFallback.value) {
            fallbackGateway.stopListening()
        } else {
            runOnMain {
                runCatching { recognizerHandle?.cancel() }
            }
        }
        _rmsLevel.value = 0f
        if (_state.value.isListening || _state.value is VoiceRecognitionState.Processing) {
            _lastRecognitionResult.value = VoiceRecognitionResult.Cancelled
            _state.value = VoiceRecognitionState.Idle
        }
    }

    override fun reset() {
        sessionCounter.incrementAndGet()
        fallbackCollectorJob?.cancel()
        fallbackCollectorJob = null
        if (_isUsingFallback.value) {
            fallbackGateway.reset()
        }
        _isUsingFallback.value = false
        _partialText.value = ""
        _rmsLevel.value = 0f
        _lastRecognitionResult.value = null
        _state.value = VoiceRecognitionState.Idle
    }

    override fun destroy() {
        sessionCounter.incrementAndGet()
        fallbackCollectorJob?.cancel()
        fallbackCollectorJob = null
        val toDestroy = recognizerHandle
        recognizerHandle = null
        if (toDestroy != null) {
            runOnMain {
                runCatching {
                    toDestroy.cancel()
                    toDestroy.destroy()
                }
            }
        }
        _rmsLevel.value = 0f
        _partialText.value = ""
        _state.value = VoiceRecognitionState.Idle
    }

    private suspend fun startViaFallback(antiEchoDelayMs: Long, sessionId: Long) {
        if (antiEchoDelayMs > 0L) {
            delay(antiEchoDelayMs)
            if (sessionCounter.get() != sessionId) return
        }

        _isUsingFallback.value = true
        ensureFallbackMirroring()
        fallbackGateway.reset()
        fallbackGateway.startListening()
    }

    private fun ensureFallbackMirroring() {
        if (fallbackCollectorJob?.isActive == true) return
        fallbackCollectorJob = scope.launch {
            var sawListening = false
            fallbackGateway.state.collect { fbState ->
                if (!_isUsingFallback.value) return@collect
                when (fbState) {
                    VoiceRecognitionState.Listening -> {
                        sawListening = true
                        _state.value = fbState
                    }

                    VoiceRecognitionState.Processing -> _state.value = fbState

                    is VoiceRecognitionState.Result -> {
                        sawListening = false
                        _partialText.value = fbState.text
                        _lastRecognitionResult.value = VoiceRecognitionResult.Success(fbState.text)
                        _state.value = fbState
                    }

                    is VoiceRecognitionState.Error -> {
                        sawListening = false
                        _lastRecognitionResult.value = VoiceRecognitionResult.Error(fbState.code, fbState.message)
                        _state.value = fbState
                    }

                    VoiceRecognitionState.Idle -> {
                        if (sawListening) {
                            sawListening = false
                            _lastRecognitionResult.value = VoiceRecognitionResult.Cancelled
                        }
                        _state.value = VoiceRecognitionState.Idle
                    }
                }
            }
        }
    }

    private fun createListener(sessionId: Long): RecognitionListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onBeginningOfSpeech() = Unit

        override fun onRmsChanged(rmsdB: Float) {
            if (sessionCounter.get() != sessionId) return
            _rmsLevel.value = rmsdB
        }

        override fun onBufferReceived(buffer: ByteArray?) = Unit

        override fun onEndOfSpeech() {
            if (sessionCounter.get() != sessionId) return
            if (_state.value.isListening) {
                _state.value = VoiceRecognitionState.Processing
            }
        }

        override fun onError(error: Int) {
            if (sessionCounter.get() != sessionId) return
            _rmsLevel.value = 0f

            val mappedResult: VoiceRecognitionResult
            val errorCode: ErrorCode
            val message: String

            when (error) {
                SpeechRecognizer.ERROR_NO_MATCH,
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
                -> {
                    mappedResult = VoiceRecognitionResult.NoSpeech
                    errorCode = ErrorCode.AUDIO_ERROR
                    message = "Nessun parlato rilevato."
                }

                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                    errorCode = ErrorCode.MISSING_PERMISSION
                    message = "Permesso microfono negato."
                    mappedResult = VoiceRecognitionResult.Error(errorCode, message)
                }

                SpeechRecognizer.ERROR_NETWORK,
                SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
                -> {
                    errorCode = ErrorCode.NETWORK_ERROR
                    message = "Servizio vocale offline non disponibile o errore di rete."
                    mappedResult = VoiceRecognitionResult.Error(errorCode, message)
                }

                SpeechRecognizer.ERROR_AUDIO -> {
                    errorCode = ErrorCode.AUDIO_ERROR
                    message = "Audio microfono non chiaro o troppo breve."
                    mappedResult = VoiceRecognitionResult.Error(errorCode, message)
                }

                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> {
                    errorCode = ErrorCode.CLIENT_BUSY
                    message = "Riconoscitore vocale momentaneamente occupato."
                    mappedResult = VoiceRecognitionResult.Error(errorCode, message)
                }

                else -> {
                    errorCode = ErrorCode.RECOGNIZER_ERROR
                    message = "Errore nel riconoscimento vocale ($error)."
                    mappedResult = VoiceRecognitionResult.Error(errorCode, message)
                }
            }

            _lastRecognitionResult.value = mappedResult
            _state.value = VoiceRecognitionState.Error(errorCode, message)
        }

        override fun onResults(results: Bundle?) {
            if (sessionCounter.get() != sessionId) return
            _rmsLevel.value = 0f
            val recognized = results
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull { it.isNotBlank() }
                ?.trim()

            if (!recognized.isNullOrBlank()) {
                _partialText.value = recognized
                _lastRecognitionResult.value = VoiceRecognitionResult.Success(recognized)
                _state.value = VoiceRecognitionState.Result(recognized)
            } else {
                val msg = "Nessun parlato rilevato."
                _lastRecognitionResult.value = VoiceRecognitionResult.NoSpeech
                _state.value = VoiceRecognitionState.Error(ErrorCode.AUDIO_ERROR, msg)
            }
        }

        override fun onPartialResults(partialResults: Bundle?) {
            if (sessionCounter.get() != sessionId) return
            val partial = partialResults
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull { it.isNotBlank() }
                ?.trim()
                ?: return
            _partialText.value = partial
        }

        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    private fun createSpeechIntent(): Intent =
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, ITALIAN_BCP47)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, ITALIAN_BCP47)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1_500L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1_200L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 800L)
        }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    companion object {
        private const val ITALIAN_BCP47 = "it-IT"
    }
}
