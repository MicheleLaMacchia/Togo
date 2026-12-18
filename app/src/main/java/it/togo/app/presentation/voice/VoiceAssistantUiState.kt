package it.togo.app.presentation.voice

import it.togo.app.domain.parser.ParsedCommand
import it.togo.app.domain.voice.VoiceDialogSnapshot
import it.togo.app.domain.voice.VoiceRecognitionState

/**
 * Richiesta di apertura diretta della scheda manuale (tipicamente [NewProductForm])
 * quando il prodotto non esiste in catalogo o l'utente seleziona "Inserisci a mano".
 */
data class VoiceManualHandoff(
    val command: ParsedCommand,
    val openNewProductForm: Boolean = true,
    val suggestedLevel3Id: Long? = null,
)

/**
 * Stato UI completo ed effimero (solo in memoria) dell'assistente vocale conversazionale.
 */
data class VoiceAssistantUiState(
    val isVisible: Boolean = false,
    val snapshot: VoiceDialogSnapshot = VoiceDialogSnapshot(),
    val recognitionState: VoiceRecognitionState = VoiceRecognitionState.Idle,
    val partialTranscript: String = "",
    val rmsLevel: Float = 0f,
    val isSpeaking: Boolean = false,
    val isMuted: Boolean = false,
    val isUsingFallbackRecognizer: Boolean = false,
    val promptText: String = "",
    val completionMessage: String? = null,
)
