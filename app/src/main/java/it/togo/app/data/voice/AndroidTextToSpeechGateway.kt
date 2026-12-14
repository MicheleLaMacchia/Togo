package it.togo.app.data.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import it.togo.app.domain.voice.TextToSpeechGateway
import it.togo.app.domain.voice.TextToSpeechState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.resume

/**
 * Astrazione testabile sopra [TextToSpeech] nativo Android.
 */
interface NativeTtsHandle {
    fun setLanguage(locale: Locale): Int
    fun setOnUtteranceProgressListener(listener: UtteranceProgressListener): Int
    fun speak(text: String, utteranceId: String): Int
    fun stop(): Int
    fun shutdown()
}

private class AndroidNativeTtsHandle(
    private val tts: TextToSpeech,
) : NativeTtsHandle {
    override fun setLanguage(locale: Locale): Int = tts.setLanguage(locale)

    override fun setOnUtteranceProgressListener(listener: UtteranceProgressListener): Int =
        tts.setOnUtteranceProgressListener(listener)

    override fun speak(text: String, utteranceId: String): Int =
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)

    override fun stop(): Int = tts.stop()

    override fun shutdown() {
        tts.shutdown()
    }
}

/**
 * Implementazione Android locale (offline-friendly, €0) di [TextToSpeechGateway].
 */
class AndroidTextToSpeechGateway(
    context: Context,
    private val ttsFactory: (Context, TextToSpeech.OnInitListener) -> NativeTtsHandle = { ctx, listener ->
        AndroidNativeTtsHandle(TextToSpeech(ctx, listener))
    },
    private val initTimeoutMs: Long = DEFAULT_INIT_TIMEOUT_MS,
    private val utteranceTimeoutMs: Long = DEFAULT_UTTERANCE_TIMEOUT_MS,
) : TextToSpeechGateway {

    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val initMutex = Mutex()
    private val speakMutex = Mutex()

    private val _state = MutableStateFlow(TextToSpeechState())
    override val state: StateFlow<TextToSpeechState> = _state.asStateFlow()

    @Volatile
    private var handle: NativeTtsHandle? = null

    @Volatile
    private var initialized: Boolean = false

    @Volatile
    private var activeUtteranceId: String? = null

    @Volatile
    private var activeContinuation: CancellableContinuation<Boolean>? = null

    @Volatile
    private var currentFocusRequest: Any? = null

    private val legacyFocusListener = AudioManager.OnAudioFocusChangeListener { }

    override suspend fun speak(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || _state.value.isMuted) {
            return true
        }

        return speakMutex.withLock {
            if (_state.value.isMuted) {
                return@withLock true
            }

            val engine = ensureInitialized() ?: run {
                _state.update { it.copy(isSpeaking = false, isAvailable = false) }
                return@withLock false
            }

            val utteranceId = UUID.randomUUID().toString()
            requestTransientAudioFocus()
            _state.update { it.copy(isSpeaking = true, isAvailable = true) }

            try {
                val result = withTimeoutOrNull(utteranceTimeoutMs) {
                    suspendCancellableCoroutine { cont ->
                        activeUtteranceId = utteranceId
                        activeContinuation = cont

                        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                            override fun onStart(id: String?) = Unit

                            override fun onDone(id: String?) {
                                if (id == utteranceId) {
                                    completeActiveUtterance(true)
                                }
                            }

                            @Deprecated("Deprecated in API 21")
                            override fun onError(id: String?) {
                                if (id == utteranceId) {
                                    completeActiveUtterance(false)
                                }
                            }

                            override fun onError(id: String?, errorCode: Int) {
                                if (id == utteranceId) {
                                    completeActiveUtterance(false)
                                }
                            }

                            override fun onStop(id: String?, interrupted: Boolean) {
                                if (id == utteranceId) {
                                    completeActiveUtterance(false)
                                }
                            }
                        })

                        cont.invokeOnCancellation {
                            runCatching { engine.stop() }
                            completeActiveUtterance(false)
                        }

                        if (_state.value.isMuted) {
                            completeActiveUtterance(true)
                            return@suspendCancellableCoroutine
                        }

                        val speakCode = runCatching {
                            engine.speak(trimmed, utteranceId)
                        }.getOrDefault(TextToSpeech.ERROR)

                        if (speakCode != TextToSpeech.SUCCESS) {
                            completeActiveUtterance(false)
                        }
                    }
                }
                result ?: false
            } catch (e: CancellationException) {
                runCatching { engine.stop() }
                throw e
            } finally {
                clearActiveUtterance()
                _state.update { it.copy(isSpeaking = false) }
                abandonTransientAudioFocus()
            }
        }
    }

    override fun stop() {
        runCatching { handle?.stop() }
        _state.update { it.copy(isSpeaking = false) }
        completeActiveUtterance(false)
        abandonTransientAudioFocus()
    }

    override fun setMuted(muted: Boolean) {
        _state.update { it.copy(isMuted = muted) }
        if (muted) {
            stop()
        }
    }

    override fun shutdown() {
        stop()
        runCatching { handle?.shutdown() }
        handle = null
        initialized = false
    }

    private suspend fun ensureInitialized(): NativeTtsHandle? {
        if (initialized && handle != null) return handle
        return initMutex.withLock {
            if (initialized && handle != null) return@withLock handle

            val initDeferred = CompletableDeferred<Int>()
            val created = runCatching {
                ttsFactory(appContext) { status ->
                    initDeferred.complete(status)
                }
            }.getOrNull() ?: return@withLock null

            handle = created
            val status = withTimeoutOrNull(initTimeoutMs) { initDeferred.await() }
            if (status != TextToSpeech.SUCCESS) {
                runCatching { created.shutdown() }
                handle = null
                initialized = false
                return@withLock null
            }

            val langResult = selectItalianLanguage(created)
            if (!langResult) {
                runCatching { created.shutdown() }
                handle = null
                initialized = false
                return@withLock null
            }

            initialized = true
            created
        }
    }

    private fun selectItalianLanguage(engine: NativeTtsHandle): Boolean {
        val candidates = listOf(Locale("it", "IT"), Locale.ITALIAN)
        for (locale in candidates) {
            val code = runCatching { engine.setLanguage(locale) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
            if (code != TextToSpeech.LANG_MISSING_DATA && code != TextToSpeech.LANG_NOT_SUPPORTED) {
                return true
            }
        }
        return false
    }

    private fun completeActiveUtterance(success: Boolean) {
        val cont = activeContinuation
        activeContinuation = null
        activeUtteranceId = null
        if (cont != null && cont.isActive) {
            cont.resume(success)
        }
    }

    private fun clearActiveUtterance() {
        activeContinuation = null
        activeUtteranceId = null
    }

    @Suppress("DEPRECATION")
    private fun requestTransientAudioFocus() {
        val manager = audioManager ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                    .setAudioAttributes(attrs)
                    .setOnAudioFocusChangeListener(legacyFocusListener)
                    .build()
                currentFocusRequest = req
                manager.requestAudioFocus(req)
            } else {
                manager.requestAudioFocus(
                    legacyFocusListener,
                    AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK,
                )
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun abandonTransientAudioFocus() {
        val manager = audioManager ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val req = currentFocusRequest as? AudioFocusRequest
                if (req != null) {
                    manager.abandonAudioFocusRequest(req)
                    currentFocusRequest = null
                }
            } else {
                manager.abandonAudioFocus(legacyFocusListener)
            }
        }
    }

    companion object {
        const val DEFAULT_INIT_TIMEOUT_MS = 2_500L
        const val DEFAULT_UTTERANCE_TIMEOUT_MS = 12_000L
    }
}
