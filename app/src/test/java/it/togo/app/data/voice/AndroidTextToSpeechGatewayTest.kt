package it.togo.app.data.voice

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.async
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
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AndroidTextToSpeechGatewayTest {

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
    fun `speak attende onDone e ripristina isSpeaking a false`() = runBlocking {
        val fakeHandle = FakeNativeTtsHandle()
        val gateway = AndroidTextToSpeechGateway(
            context = context,
            ttsFactory = { _, listener ->
                listener.onInit(TextToSpeech.SUCCESS)
                fakeHandle
            },
        )

        val spokenDeferred = async { gateway.speak("Aggiunto.") }
        // Attendi che speak abbia consegnato l'utterance al motore nativo
        var guard = 0
        while (fakeHandle.lastUtteranceId == null && guard++ < 50) {
            kotlinx.coroutines.delay(5)
        }

        assertEquals("Aggiunto.", fakeHandle.lastSpokenText)
        assertTrue(gateway.state.value.isSpeaking)

        fakeHandle.listener?.onDone(fakeHandle.lastUtteranceId)
        val result = spokenDeferred.await()

        assertTrue(result)
        assertFalse(gateway.state.value.isSpeaking)
        assertEquals(Locale("it", "IT"), fakeHandle.selectedLocales.firstOrNull())
    }

    @Test
    fun `mute evita la sintesi vocale e stop interrompe utterance attiva`() = runBlocking {
        val fakeHandle = FakeNativeTtsHandle()
        val gateway = AndroidTextToSpeechGateway(
            context = context,
            ttsFactory = { _, listener ->
                listener.onInit(TextToSpeech.SUCCESS)
                fakeHandle
            },
        )

        gateway.setMuted(true)
        assertTrue(gateway.speak("Confermi?"))
        assertEquals(0, fakeHandle.speakCalls)

        gateway.setMuted(false)
        val job = async { gateway.speak("Confermi di aggiungere Pizza Surgelata?") }
        var guard = 0
        while (fakeHandle.speakCalls == 0 && guard++ < 50) {
            kotlinx.coroutines.delay(5)
        }
        assertEquals(1, fakeHandle.speakCalls)

        gateway.setMuted(true)
        val interrupted = job.await()

        assertFalse(interrupted)
        assertFalse(gateway.state.value.isSpeaking)
        assertTrue(fakeHandle.stoppedCount >= 1)
    }

    @Test
    fun `init fallita marca isAvailable false e ritorna false senza bloccarsi`() = runBlocking {
        val gateway = AndroidTextToSpeechGateway(
            context = context,
            ttsFactory = { _, listener ->
                listener.onInit(TextToSpeech.ERROR)
                FakeNativeTtsHandle()
            },
        )

        val result = gateway.speak("Ciao")

        assertFalse(result)
        assertFalse(gateway.state.value.isAvailable)
        assertFalse(gateway.state.value.isSpeaking)
    }

    @Test
    fun `shutdown rilascia le risorse native`() = runBlocking {
        val fakeHandle = FakeNativeTtsHandle()
        val gateway = AndroidTextToSpeechGateway(
            context = context,
            ttsFactory = { _, listener ->
                listener.onInit(TextToSpeech.SUCCESS)
                fakeHandle
            },
        )
        val job = async { gateway.speak("Test") }
        var guard = 0
        while (fakeHandle.lastUtteranceId == null && guard++ < 50) {
            kotlinx.coroutines.delay(5)
        }
        fakeHandle.listener?.onDone(fakeHandle.lastUtteranceId)
        job.await()

        gateway.shutdown()

        assertTrue(fakeHandle.wasShutdown)
    }

    private class FakeNativeTtsHandle : NativeTtsHandle {
        val selectedLocales = mutableListOf<Locale>()
        var listener: UtteranceProgressListener? = null
        var lastSpokenText: String? = null
        var lastUtteranceId: String? = null
        var speakCalls: Int = 0
        var stoppedCount: Int = 0
        var wasShutdown: Boolean = false

        override fun setLanguage(locale: Locale): Int {
            selectedLocales += locale
            return TextToSpeech.LANG_COUNTRY_AVAILABLE
        }

        override fun setOnUtteranceProgressListener(listener: UtteranceProgressListener): Int {
            this.listener = listener
            return TextToSpeech.SUCCESS
        }

        override fun speak(text: String, utteranceId: String): Int {
            speakCalls++
            lastSpokenText = text
            lastUtteranceId = utteranceId
            return TextToSpeech.SUCCESS
        }

        override fun stop(): Int {
            stoppedCount++
            return TextToSpeech.SUCCESS
        }

        override fun shutdown() {
            wasShutdown = true
        }
    }
}
