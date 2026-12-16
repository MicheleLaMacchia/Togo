package it.togo.app.domain.voice

/**
 * Policy di retry e messaggi utente per gli errori vocali.
 */
object VoiceErrorRecovery {

    /**
     * Verifica se l'errore permette retry.
     */
    fun canRetry(code: ErrorCode): Boolean = when (code) {
        ErrorCode.MISSING_PERMISSION -> false
        ErrorCode.NOT_AVAILABLE -> false
        else -> true
    }

    /**
     * Messaggio user-friendly per l'errore.
     */
    fun getUserMessage(code: ErrorCode): String = when (code) {
        ErrorCode.MISSING_PERMISSION -> "Permesso microfono non concesso. Vai a Impostazioni per attivarlo."
        ErrorCode.NOT_AVAILABLE -> "Riconoscimento vocale non disponibile su questo dispositivo."
        ErrorCode.NETWORK_ERROR -> "Errore di rete. Riprova."
        ErrorCode.RECOGNIZER_ERROR -> "Errore del riconoscitore. Riprova."
        ErrorCode.AUDIO_ERROR -> "Audio non valido o troppo breve. Riprova più forte."
        ErrorCode.CLIENT_BUSY -> "Riconoscitore occupato. Riprova tra poco."
        ErrorCode.UNKNOWN -> "Errore imprevisto. Riprova."
    }
}