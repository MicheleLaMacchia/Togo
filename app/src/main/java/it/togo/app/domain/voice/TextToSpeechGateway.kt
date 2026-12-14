package it.togo.app.domain.voice

import kotlinx.coroutines.flow.StateFlow

/**
 * Stato osservabile della sintesi vocale in italiano.
 */
data class TextToSpeechState(
    val isSpeaking: Boolean = false,
    val isMuted: Boolean = false,
    val isAvailable: Boolean = true,
)

/**
 * Gateway dominio per la sintesi vocale locale (Android TextToSpeech, zero costi).
 */
interface TextToSpeechGateway {
    val state: StateFlow<TextToSpeechState>

    /**
     * Pronuncia [text] sospendendo fino al termine della riproduzione.
     * Ritorna true se pronunciato o saltato perché muto; false se interrotto o non disponibile.
     */
    suspend fun speak(text: String): Boolean

    /** Interrompe immediatamente la pronuncia in corso. */
    fun stop()

    /** Attiva/disattiva il muto TTS; attivandolo interrompe la pronuncia corrente. */
    fun setMuted(muted: Boolean)

    /** Rilascia le risorse native del motore TTS. */
    fun shutdown()
}
