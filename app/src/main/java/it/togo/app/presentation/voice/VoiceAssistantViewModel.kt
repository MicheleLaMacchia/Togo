package it.togo.app.presentation.voice

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import it.togo.app.domain.model.CanonicalProduct
import it.togo.app.domain.model.CategorySuggestion
import it.togo.app.domain.model.ResolutionOption
import it.togo.app.domain.model.UserAttributeType
import it.togo.app.domain.parser.ParsedCommand
import it.togo.app.domain.repository.UserAttributeRepository
import it.togo.app.domain.voice.ConversationalVoiceGateway
import it.togo.app.domain.voice.TextToSpeechGateway
import it.togo.app.domain.voice.VoiceDialogEngine
import it.togo.app.domain.voice.VoiceDialogSnapshot
import it.togo.app.domain.voice.VoiceDialogStep
import it.togo.app.domain.voice.VoiceRecognitionResult
import it.togo.app.domain.voice.VoiceRecognitionState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

/**
 * ViewModel dell'assistente vocale conversazionale.
 *
 * Coordina in memoria [VoiceDialogEngine], [TextToSpeechGateway] e [ConversationalVoiceGateway]
 * garantendo mutua esclusione hardware tra sintesi vocale e microfono (con buffer anti-eco)
 * ed esponendo azioni touch immediate per ogni stato.
 *
 * Privacy: nessun testo riconosciuto o pronunciato viene persistito in log, preferenze,
 * bundle o database; il solo elenco di marche custom note è osservato in memoria da
 * [UserAttributeRepository].
 */
class VoiceAssistantViewModel(
    private val dialogEngine: VoiceDialogEngine,
    private val ttsGateway: TextToSpeechGateway,
    private val voiceGateway: ConversationalVoiceGateway,
    private val userAttributeRepository: UserAttributeRepository? = null,
    private val antiEchoDelayMs: Long = ConversationalVoiceGateway.DEFAULT_ANTI_ECHO_DELAY_MS,
    private val postSaveCloseDelayMs: Long = DEFAULT_POST_SAVE_CLOSE_DELAY_MS,
) : ViewModel() {

    private val _uiState = MutableStateFlow(VoiceAssistantUiState())
    val uiState: StateFlow<VoiceAssistantUiState> = _uiState.asStateFlow()

    private val _manualHandoff = MutableSharedFlow<VoiceManualHandoff>(extraBufferCapacity = 1)
    val manualHandoff: SharedFlow<VoiceManualHandoff> = _manualHandoff.asSharedFlow()

    @Volatile
    private var knownUserBrands: List<String> = emptyList()

    private val turnSessionCounter = AtomicLong(0L)
    private var activeTurnJob: Job? = null

    init {
        observeUserBrands()
        observeGateways()
    }

    private fun observeUserBrands() {
        val repo = userAttributeRepository ?: return
        viewModelScope.launch {
            try {
                repo.observe(UserAttributeType.BRAND).collect { attrs ->
                    knownUserBrands = attrs.map { it.value }.filter { it.isNotBlank() }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Best-effort: le marche default restano comunque disponibili.
            }
        }
    }

    private fun observeGateways() {
        viewModelScope.launch {
            ttsGateway.state.collect { ttsState ->
                _uiState.update {
                    it.copy(
                        isSpeaking = ttsState.isSpeaking,
                        isMuted = ttsState.isMuted,
                    )
                }
            }
        }
        viewModelScope.launch {
            voiceGateway.state.collect { recState ->
                _uiState.update { it.copy(recognitionState = recState) }
            }
        }
        viewModelScope.launch {
            voiceGateway.partialText.collect { partial ->
                _uiState.update { it.copy(partialTranscript = partial) }
            }
        }
        viewModelScope.launch {
            voiceGateway.rmsLevel.collect { rms ->
                _uiState.update { it.copy(rmsLevel = rms) }
            }
        }
        viewModelScope.launch {
            voiceGateway.isUsingFallback.collect { fallback ->
                _uiState.update { it.copy(isUsingFallbackRecognizer = fallback) }
            }
        }
    }

    fun startSession() {
        interruptAudioAndTurn()
        val initial = dialogEngine.startSession()
        _uiState.update {
            it.copy(
                isVisible = true,
                snapshot = initial,
                partialTranscript = "",
                rmsLevel = 0f,
                promptText = INITIAL_PROMPT_TEXT,
                completionMessage = null,
            )
        }
        launchTurnDriver(initial, applyAntiEcho = false)
    }

    fun toggleMute() {
        val nextMuted = !_uiState.value.isMuted
        ttsGateway.setMuted(nextMuted)
        _uiState.update { it.copy(isMuted = nextMuted) }
    }

    fun onCandidateSelected(product: CanonicalProduct) {
        launchUserAction { snap -> dialogEngine.selectCandidate(snap, product) }
    }

    fun onCategorySelected(suggestion: CategorySuggestion) {
        launchUserAction { snap -> dialogEngine.selectCategorySuggestion(snap, suggestion) }
    }

    fun onCategoryParked(isFood: Boolean) {
        launchUserAction { snap -> dialogEngine.parkUnclassified(snap, isFood) }
    }

    fun onQuickReply(utterance: String) {
        launchUserAction { snap -> dialogEngine.onUtterance(snap, utterance, knownUserBrands) }
    }

    fun onSkipStep() {
        launchUserAction { snap -> dialogEngine.skipCurrentStep(snap) }
    }

    fun onFinishOrConfirm() {
        launchUserAction { snap -> dialogEngine.finishEarlyOrConfirm(snap) }
    }

    fun onDuplicateOptionSelected(option: ResolutionOption) {
        launchUserAction { snap -> dialogEngine.selectDuplicateOption(snap, option) }
    }

    fun onRetryListening() {
        interruptAudioAndTurn()
        val current = _uiState.value.snapshot
        if (current.isTerminal) return
        val next = if (current.step is VoiceDialogStep.RetryPaused) {
            dialogEngine.retryPausedStep(current)
        } else {
            current.copy(shouldListenNext = true)
        }
        applySnapshotAndDrive(next, applyAntiEcho = true)
    }

    fun onOpenManualInput() {
        interruptAudioAndTurn()
        val current = _uiState.value.snapshot
        if (current.step == VoiceDialogStep.Idle || current.step == VoiceDialogStep.ListeningInitial) {
            val prefillName = _uiState.value.partialTranscript.trim()
                .ifBlank { current.lastHeardText.orEmpty() }
            val cmd = current.initialCommand ?: ParsedCommand(productName = prefillName)
            emitHandoffAndClose(cmd.copy(productName = prefillName), openNewProductForm = true)
            return
        }
        val next = dialogEngine.requestManualInput(current)
        applySnapshotAndDrive(next, applyAntiEcho = false)
    }

    fun onCancel() {
        interruptAudioAndTurn()
        val next = dialogEngine.cancel(_uiState.value.snapshot)
        _uiState.update {
            it.copy(
                isVisible = false,
                snapshot = next,
                partialTranscript = "",
                rmsLevel = 0f,
                promptText = "",
                completionMessage = null,
            )
        }
    }

    private fun launchUserAction(
        transition: suspend (VoiceDialogSnapshot) -> VoiceDialogSnapshot,
    ) {
        interruptAudioAndTurn()
        val snapshot = _uiState.value.snapshot
        if (snapshot.isTerminal) return

        val token = turnSessionCounter.incrementAndGet()
        activeTurnJob = viewModelScope.launch {
            val next = transition(snapshot)
            if (turnSessionCounter.get() != token) return@launch
            executeTurnCycle(next, token, applyAntiEcho = true)
        }
    }

    private fun applySnapshotAndDrive(
        snapshot: VoiceDialogSnapshot,
        applyAntiEcho: Boolean,
    ) {
        _uiState.update {
            it.copy(
                snapshot = snapshot,
                promptText = displayPromptFor(snapshot),
                completionMessage = (snapshot.step as? VoiceDialogStep.CompletedSaved)?.spokenConfirmation,
            )
        }
        launchTurnDriver(snapshot, applyAntiEcho = applyAntiEcho)
    }

    private fun launchTurnDriver(
        snapshot: VoiceDialogSnapshot,
        applyAntiEcho: Boolean,
    ) {
        val token = turnSessionCounter.incrementAndGet()
        activeTurnJob = viewModelScope.launch {
            executeTurnCycle(snapshot, token, applyAntiEcho)
        }
    }

    private suspend fun executeTurnCycle(
        initialSnapshot: VoiceDialogSnapshot,
        sessionToken: Long,
        applyAntiEcho: Boolean,
    ) {
        var current = initialSnapshot
        var needsAntiEcho = applyAntiEcho

        while (turnSessionCounter.get() == sessionToken) {
            _uiState.update {
                it.copy(
                    snapshot = current,
                    partialTranscript = "",
                    promptText = displayPromptFor(current),
                    completionMessage = (current.step as? VoiceDialogStep.CompletedSaved)?.spokenConfirmation,
                )
            }

            // 1. Sintesi TTS (in mutua esclusione con il microfono)
            val toSpeak = current.promptToSpeak
            var spokeAudibly = false
            if (!toSpeak.isNullOrBlank() && !_uiState.value.isMuted) {
                voiceGateway.stopListening()
                ttsGateway.speak(toSpeak)
                spokeAudibly = true
                if (turnSessionCounter.get() != sessionToken) return
            }

            // 2. Gestione stati terminali
            when (val step = current.step) {
                is VoiceDialogStep.HandoffManualNewProduct -> {
                    val handoffCmd = step.prefillCommand.copy(
                        productName = step.prefillName.ifBlank { step.prefillCommand.productName },
                    )
                    emitHandoffAndClose(
                        command = handoffCmd,
                        openNewProductForm = (current.selectedProduct == null),
                        suggestedLevel3Id = step.suggestedLevel3Id,
                    )
                    return
                }

                is VoiceDialogStep.CompletedSaved -> {
                    if (postSaveCloseDelayMs > 0L) {
                        delay(postSaveCloseDelayMs)
                    }
                    if (turnSessionCounter.get() == sessionToken) {
                        closeSheetResettingSession()
                    }
                    return
                }

                VoiceDialogStep.Cancelled -> {
                    closeSheetResettingSession()
                    return
                }

                else -> Unit
            }

            // 3. Se lo step corrente è in pausa, attendiamo input touch o Riprova
            if (!current.shouldListenNext) {
                voiceGateway.reset()
                return
            }

            // 4. Apri ascolto con eventuale buffer anti-eco dopo TTS
            val bufferMs = if (needsAntiEcho && spokeAudibly && antiEchoDelayMs > 0L) {
                antiEchoDelayMs
            } else {
                0L
            }

            val outcome = listenSingleTurn(bufferMs)
            if (turnSessionCounter.get() != sessionToken) return

            current = when (outcome) {
                is VoiceRecognitionResult.Success ->
                    dialogEngine.onUtterance(current, outcome.text, knownUserBrands)

                VoiceRecognitionResult.NoSpeech,
                VoiceRecognitionResult.Cancelled,
                is VoiceRecognitionResult.Error,
                -> dialogEngine.onRecognitionFailure(current, outcome)
            }
            needsAntiEcho = true
        }
    }

    private suspend fun listenSingleTurn(antiEchoMs: Long): VoiceRecognitionResult {
        voiceGateway.reset()
        var sawActive = false
        val deferred = CompletableDeferred<VoiceRecognitionResult>()

        val collectorJob = viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            voiceGateway.state.collect { recState ->
                when (recState) {
                    VoiceRecognitionState.Listening,
                    VoiceRecognitionState.Processing,
                    -> sawActive = true

                    is VoiceRecognitionState.Result -> {
                        if (!deferred.isCompleted) {
                            deferred.complete(VoiceRecognitionResult.Success(recState.text))
                        }
                    }

                    is VoiceRecognitionState.Error -> {
                        if (!deferred.isCompleted) {
                            val mapped = voiceGateway.lastRecognitionResult.value
                                ?: VoiceRecognitionResult.Error(recState.code, recState.message)
                            deferred.complete(mapped)
                        }
                    }

                    VoiceRecognitionState.Idle -> {
                        if (sawActive && !deferred.isCompleted) {
                            val mapped = voiceGateway.lastRecognitionResult.value
                                ?: VoiceRecognitionResult.Cancelled
                            deferred.complete(mapped)
                        }
                    }
                }
            }
        }

        return try {
            voiceGateway.startListeningWithAntiEcho(antiEchoMs)
            deferred.await()
        } finally {
            collectorJob.cancel()
        }
    }

    private fun displayPromptFor(snapshot: VoiceDialogSnapshot): String {
        val spoken = snapshot.promptToSpeak
        if (!spoken.isNullOrBlank()) return spoken
        return when (val step = snapshot.step) {
            VoiceDialogStep.ListeningInitial -> INITIAL_PROMPT_TEXT
            is VoiceDialogStep.RetryPaused -> step.reason
            is VoiceDialogStep.CompletedSaved -> step.spokenConfirmation
            else -> ""
        }
    }

    private fun emitHandoffAndClose(
        command: ParsedCommand,
        openNewProductForm: Boolean,
        suggestedLevel3Id: Long? = null,
    ) {
        closeSheetResettingSession()
        _manualHandoff.tryEmit(VoiceManualHandoff(command, openNewProductForm, suggestedLevel3Id))
    }

    private fun closeSheetResettingSession() {
        voiceGateway.reset()
        _uiState.update {
            VoiceAssistantUiState(isMuted = it.isMuted)
        }
    }

    private fun interruptAudioAndTurn() {
        turnSessionCounter.incrementAndGet()
        activeTurnJob?.cancel()
        activeTurnJob = null
        ttsGateway.stop()
        voiceGateway.stopListening()
        voiceGateway.reset()
    }

    override fun onCleared() {
        interruptAudioAndTurn()
        ttsGateway.shutdown()
        voiceGateway.destroy()
        super.onCleared()
    }

    companion object {
        const val INITIAL_PROMPT_TEXT = "Dimmi pure cosa vuoi aggiungere, ad esempio \"aggiungi la pizza\"."
        const val DEFAULT_POST_SAVE_CLOSE_DELAY_MS = 450L
    }
}
