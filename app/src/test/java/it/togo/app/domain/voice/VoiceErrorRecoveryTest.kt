package it.togo.app.domain.voice

import org.junit.Assert.*
import org.junit.Test

/**
 * Test JVM per VoiceErrorRecovery.
 * Verifica canRetry e messaggi utente.
 */
class VoiceErrorRecoveryTest {

    @Test
    fun `MISSING_PERMISSION non permette retry`() {
        assertFalse(VoiceErrorRecovery.canRetry(ErrorCode.MISSING_PERMISSION))
    }

    @Test
    fun `NOT_AVAILABLE non permette retry`() {
        assertFalse(VoiceErrorRecovery.canRetry(ErrorCode.NOT_AVAILABLE))
    }

    @Test
    fun `NETWORK_ERROR permette retry`() {
        assertTrue(VoiceErrorRecovery.canRetry(ErrorCode.NETWORK_ERROR))
    }

    @Test
    fun `messaggio MISSING_PERMISSION user-friendly`() {
        val msg = VoiceErrorRecovery.getUserMessage(ErrorCode.MISSING_PERMISSION)

        assertTrue(msg.contains("Permesso microfono"))
        assertTrue(msg.contains("Impostazioni"))
    }

    @Test
    fun `messaggio NOT_AVAILABLE user-friendly`() {
        val msg = VoiceErrorRecovery.getUserMessage(ErrorCode.NOT_AVAILABLE)

        assertTrue(msg.contains("non disponibile"))
    }

    @Test
    fun `messaggio NETWORK_ERROR user-friendly`() {
        val msg = VoiceErrorRecovery.getUserMessage(ErrorCode.NETWORK_ERROR)

        assertTrue(msg.contains("rete"))
    }

    @Test
    fun `messaggio AUDIO_ERROR user-friendly`() {
        val msg = VoiceErrorRecovery.getUserMessage(ErrorCode.AUDIO_ERROR)

        assertTrue(msg.contains("Audio"))
    }

    // La guardia JUnit assorbe l'avvio della classe; la soglia di 100ms misura
    // solo le operazioni, dopo un warm-up.
    @Test(timeout = 15_000)
    fun `operazioni recovery completate sotto 100ms`() {
        VoiceErrorRecovery.canRetry(ErrorCode.MISSING_PERMISSION)
        VoiceErrorRecovery.getUserMessage(ErrorCode.AUDIO_ERROR) // warm-up

        val start = System.nanoTime()
        VoiceErrorRecovery.canRetry(ErrorCode.MISSING_PERMISSION)
        VoiceErrorRecovery.getUserMessage(ErrorCode.AUDIO_ERROR)
        val elapsedMs = (System.nanoTime() - start) / 1_000_000
        assertTrue("operazioni recovery hanno impiegato ${elapsedMs}ms", elapsedMs < 100)
    }
}