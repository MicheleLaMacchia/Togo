package it.togo.app.domain.voice

import kotlinx.coroutines.flow.StateFlow

/**
 * Estensione conversazionale di [VoiceRecognitionGateway] con parziali in tempo reale,
 * livello microfono RMS, esito strutturato [VoiceRecognitionResult] e buffer anti-eco post-TTS.
 */
interface ConversationalVoiceGateway : VoiceRecognitionGateway {
    val partialText: StateFlow<String>
    val rmsLevel: StateFlow<Float>
    val isUsingFallback: StateFlow<Boolean>
    val lastRecognitionResult: StateFlow<VoiceRecognitionResult?>

    /**
     * Attende [antiEchoDelayMs] prima di aprire il microfono dopo un turno TTS,
     * evitando che l'eco residuo dell'altoparlante rientri nel riconoscimento.
     */
    suspend fun startListeningWithAntiEcho(antiEchoDelayMs: Long = DEFAULT_ANTI_ECHO_DELAY_MS)

    /** Rilascia il riconoscitore in-app alla chiusura della sessione. */
    fun destroy()

    companion object {
        const val DEFAULT_ANTI_ECHO_DELAY_MS = 180L
    }
}
