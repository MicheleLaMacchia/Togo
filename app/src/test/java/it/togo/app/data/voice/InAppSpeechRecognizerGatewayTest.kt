package it.togo.app.data.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.SpeechRecognizer
import androidx.test.core.app.ApplicationProvider
import it.togo.app.domain.voice.ErrorCode
import it.togo.app.domain.voice.VoiceRecognitionGateway
import it.togo.app.domain.voice.VoiceRecognitionResult
import it.togo.app.domain.voice.VoiceRecognitionState
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class InAppSpeechRecognizerGatewayTest {

    private lateinit var context: Context

    @Before
    fun setup() {
        stopKoin()
        context = ApplicationProvider.getApplicationContext()
    }

    @After
    fun tearDown() {
        stopKoin()
    }

    @Test
    fun `inApp SpeechRecognizer emette parziali RMS Processing e Result finale`() = runBlocking {
        val fakeHandle = FakeRecognizerHandle()
        val gateway = InAppSpeechRecognizerGateway(
            context = context,
            fallbackGateway = FakeFallbackGateway(),
            isRecognitionAvailableFn = { true },
            hasAudioPermissionFn = { true },
            recognizerFactory = { fakeHandle },
            mainDispatcher = Dispatchers.Unconfined,
        )

        gateway.startListening()
        assertTrue(gateway.state.value.isListening)
        assertFalse(gateway.isUsingFallback.value)
        assertEquals(1, fakeHandle.startCalls)

        fakeHandle.listener?.onRmsChanged(6.5f)
        assertEquals(6.5f, gateway.rmsLevel.value, 0.001f)

        fakeHandle.listener?.onPartialResults(bundleWithSpeech("aggiungi la"))
        assertEquals("aggiungi la", gateway.partialText.value)

        fakeHandle.listener?.onEndOfSpeech()
        assertEquals(VoiceRecognitionState.Processing, gateway.state.value)

        fakeHandle.listener?.onResults(bundleWithSpeech("aggiungi la pizza"))
        assertEquals(VoiceRecognitionState.Result("aggiungi la pizza"), gateway.state.value)
        assertEquals(VoiceRecognitionResult.Success("aggiungi la pizza"), gateway.lastRecognitionResult.value)
    }

    @Test
    fun `ERROR_NO_MATCH ed ERROR_SPEECH_TIMEOUT mappano a NoSpeech`() = runBlocking {
        val fakeHandle = FakeRecognizerHandle()
        val gateway = InAppSpeechRecognizerGateway(
            context = context,
            fallbackGateway = FakeFallbackGateway(),
            isRecognitionAvailableFn = { true },
            hasAudioPermissionFn = { true },
            recognizerFactory = { fakeHandle },
            mainDispatcher = Dispatchers.Unconfined,
        )

        gateway.startListening()
        fakeHandle.listener?.onError(SpeechRecognizer.ERROR_NO_MATCH)
        assertEquals(VoiceRecognitionResult.NoSpeech, gateway.lastRecognitionResult.value)

        gateway.reset()
        gateway.startListening()
        fakeHandle.listener?.onError(SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
        assertEquals(VoiceRecognitionResult.NoSpeech, gateway.lastRecognitionResult.value)
    }

    @Test
    fun `assenza permesso RECORD_AUDIO fallisce subito con MISSING_PERMISSION`() = runBlocking {
        val fakeHandle = FakeRecognizerHandle()
        val gateway = InAppSpeechRecognizerGateway(
            context = context,
            fallbackGateway = FakeFallbackGateway(),
            isRecognitionAvailableFn = { true },
            hasAudioPermissionFn = { false },
            recognizerFactory = { fakeHandle },
            mainDispatcher = Dispatchers.Unconfined,
        )

        gateway.startListening()

        val state = gateway.state.value as VoiceRecognitionState.Error
        assertEquals(ErrorCode.MISSING_PERMISSION, state.code)
        assertEquals(0, fakeHandle.startCalls)
    }

    @Test
    fun `antiEcho delay annullato prima dello scadere non apre il microfono`() = runBlocking {
        val fakeHandle = FakeRecognizerHandle()
        val gateway = InAppSpeechRecognizerGateway(
            context = context,
            fallbackGateway = FakeFallbackGateway(),
            isRecognitionAvailableFn = { true },
            hasAudioPermissionFn = { true },
            recognizerFactory = { fakeHandle },
            mainDispatcher = Dispatchers.Unconfined,
        )

        val job = async { gateway.startListeningWithAntiEcho(180L) }
        kotlinx.coroutines.delay(25L)
        gateway.stopListening()
        job.await()

        assertEquals(0, fakeHandle.startCalls)
    }

    @Test
    fun `SpeechRecognizer non disponibile attiva fallback automatico su RecognizerIntent gateway`() = runBlocking {
        val fallback = FakeFallbackGateway()
        val fakeHandle = FakeRecognizerHandle()
        val gateway = InAppSpeechRecognizerGateway(
            context = context,
            fallbackGateway = fallback,
            isRecognitionAvailableFn = { false },
            hasAudioPermissionFn = { true },
            recognizerFactory = { fakeHandle },
            mainDispatcher = Dispatchers.Unconfined,
        )

        gateway.startListening()

        assertTrue(gateway.isUsingFallback.value)
        assertEquals(1, fallback.startCalls)
        assertEquals(0, fakeHandle.startCalls)

        fallback.emit(VoiceRecognitionState.Listening)
        assertEquals(VoiceRecognitionState.Listening, gateway.state.value)

        fallback.emit(VoiceRecognitionState.Result("due litri di latte"))
        assertEquals(VoiceRecognitionState.Result("due litri di latte"), gateway.state.value)
        assertEquals(VoiceRecognitionResult.Success("due litri di latte"), gateway.lastRecognitionResult.value)
    }

    @Test
    fun `destroy distrugge il SpeechRecognizerHandle allocato`() = runBlocking {
        val fakeHandle = FakeRecognizerHandle()
        val gateway = InAppSpeechRecognizerGateway(
            context = context,
            fallbackGateway = FakeFallbackGateway(),
            isRecognitionAvailableFn = { true },
            hasAudioPermissionFn = { true },
            recognizerFactory = { fakeHandle },
            mainDispatcher = Dispatchers.Unconfined,
        )

        gateway.startListening()
        gateway.destroy()

        assertTrue(fakeHandle.destroyed)
        assertEquals(VoiceRecognitionState.Idle, gateway.state.value)
    }

    @Test
    fun `recognizerFactory nulla attiva fallback senza emettere Listening prematuro`() = runBlocking {
        val fallback = FakeFallbackGateway()
        val gateway = InAppSpeechRecognizerGateway(
            context = context,
            fallbackGateway = fallback,
            isRecognitionAvailableFn = { true },
            hasAudioPermissionFn = { true },
            recognizerFactory = { throw IllegalStateException("Service unavailable") },
            mainDispatcher = Dispatchers.Unconfined,
        )

        gateway.startListening()

        assertTrue(gateway.isUsingFallback.value)
        assertEquals(1, fallback.startCalls)
        assertEquals(VoiceRecognitionState.Listening, gateway.state.value)
    }

    private fun bundleWithSpeech(text: String): Bundle = Bundle().apply {
        putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(text))
    }

    private class FakeRecognizerHandle : SpeechRecognizerHandle {
        var listener: RecognitionListener? = null
        var startCalls = 0
        var destroyed = false

        override fun setRecognitionListener(listener: RecognitionListener) {
            this.listener = listener
        }

        override fun startListening(recognizerIntent: Intent) {
            startCalls++
        }

        override fun stopListening() = Unit
        override fun cancel() = Unit
        override fun destroy() {
            destroyed = true
        }
    }

    private class FakeFallbackGateway : VoiceRecognitionGateway {
        private val _state = MutableStateFlow<VoiceRecognitionState>(VoiceRecognitionState.Idle)
        override val state: StateFlow<VoiceRecognitionState> = _state
        var startCalls = 0

        override suspend fun startListening() {
            startCalls++
            _state.value = VoiceRecognitionState.Listening
        }

        override fun stopListening() {
            _state.value = VoiceRecognitionState.Idle
        }

        override fun reset() {
            _state.value = VoiceRecognitionState.Idle
        }

        fun emit(state: VoiceRecognitionState) {
            _state.value = state
        }
    }
}
