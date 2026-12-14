package it.togo.app.presentation.activelist

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.delay
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import it.togo.app.core.TogoLog
import it.togo.app.domain.action.ActionMutationResult
import it.togo.app.domain.action.buildSharedActionsText
import it.togo.app.domain.usecase.ShareListUseCase
import it.togo.app.domain.model.ActionItem
import it.togo.app.domain.model.ShoppingItem
import it.togo.app.domain.parser.ParsedCommand
import it.togo.app.domain.voice.ErrorCode
import it.togo.app.domain.voice.VoiceDialogStep
import it.togo.app.domain.voice.VoiceRecognitionState
import it.togo.app.presentation.additem.AddItemBottomSheet
import it.togo.app.presentation.voice.VoiceAssistantSheet
import it.togo.app.presentation.voice.VoiceAssistantUiState
import it.togo.app.presentation.voice.VoiceAssistantViewModel
import it.togo.app.presentation.voice.VoiceBottomSheet
import it.togo.app.presentation.voice.VoiceBottomSheetViewModel
import it.togo.app.presentation.voice.VoiceConfirmationSheet
import it.togo.app.presentation.voice.VoiceConfirmationViewModel
import it.togo.app.ui.theme.componentTokens
import it.togo.app.ui.theme.togoColors
import it.togo.app.presentation.components.dialogAccessibilityModifier
import it.togo.app.ui.theme.togoSpacing
import it.togo.app.ui.theme.togoTypography
import kotlinx.coroutines.launch
import kotlin.math.abs

internal enum class ShareSelection {
    SHOPPING,
    ACTIONS,
    BOTH,
}

internal fun buildShareIntent(
    selection: ShareSelection,
    shoppingText: String,
    actionsText: String,
): Intent {
    val subject = when (selection) {
        ShareSelection.SHOPPING -> "Lista spesa TOGO"
        ShareSelection.ACTIONS -> "Cose da fare TOGO"
        ShareSelection.BOTH -> "Lista spesa e cose da fare TOGO"
    }
    val sharedText = when (selection) {
        ShareSelection.SHOPPING -> shoppingText
        ShareSelection.ACTIONS -> actionsText
        ShareSelection.BOTH -> listOf(shoppingText, actionsText)
            .filter { it.isNotBlank() }
            .joinToString("\n\n")
    }
    return Intent(Intent.ACTION_SEND)
        .setType("text/plain")
        .putExtra(Intent.EXTRA_TEXT, sharedText)
        .putExtra(Intent.EXTRA_SUBJECT, subject)
}

@Composable
internal fun ShareSelectionDialog(
    page: ActiveListPage,
    shoppingCount: Int,
    actionsCount: Int,
    onDismiss: () -> Unit,
    onShare: (ShareSelection) -> Unit,
) {
    var selected by remember(page) {
        mutableStateOf(
            if (page == ActiveListPage.SHOPPING) ShareSelection.SHOPPING else ShareSelection.ACTIONS,
        )
    }
    val shoppingEnabled = shoppingCount > 0
    val actionsEnabled = actionsCount > 0
    val bothEnabled = shoppingEnabled && actionsEnabled
    // Il default resta la pagina corrente, anche se vuota. La conferma richiede
    // una scelta disponibile, ricalcolata a ogni aggiornamento dei conteggi.
    val selectedEnabled = when (selected) {
        ShareSelection.SHOPPING -> shoppingEnabled
        ShareSelection.ACTIONS -> actionsEnabled
        ShareSelection.BOTH -> bothEnabled
    }

    AlertDialog(
        modifier = dialogAccessibilityModifier("Condividi"),
        onDismissRequest = onDismiss,
        title = { Text("Condividi") },
        text = {
            Column(Modifier.selectableGroup()) {
                ShareSelectionOption(
                    text = "Solo spesa ($shoppingCount)",
                    selected = selected == ShareSelection.SHOPPING,
                    enabled = shoppingEnabled,
                    onClick = { selected = ShareSelection.SHOPPING },
                )
                ShareSelectionOption(
                    text = "Solo azioni ($actionsCount)",
                    selected = selected == ShareSelection.ACTIONS,
                    enabled = actionsEnabled,
                    onClick = { selected = ShareSelection.ACTIONS },
                )
                ShareSelectionOption(
                    text = "Entrambe (${shoppingCount + actionsCount})",
                    selected = selected == ShareSelection.BOTH,
                    enabled = bothEnabled,
                    onClick = { selected = ShareSelection.BOTH },
                )
            }
        },
        confirmButton = {
            androidx.compose.material3.Button(
                onClick = { if (selectedEnabled) onShare(selected) },
                enabled = selectedEnabled,
                modifier = Modifier.testTag("share_dialog_confirm"),
            ) {
                Text("Condividi")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Annulla") }
        },
    )
}

@Composable
private fun ShareSelectionOption(
    text: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = togoColors()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(
                selected = selected,
                enabled = enabled,
                role = Role.RadioButton,
                onClick = { if (enabled) onClick() },
            )
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, enabled = enabled)
        Column(Modifier.padding(start = 8.dp)) {
            Text(text, color = if (enabled) colors.inkPrimary else colors.inkMuted)
            if (!enabled) {
                Text("Nessuna voce", style = togoTypography().caption, color = colors.inkMuted)
            }
        }
    }
}

/**
 * Lista Attiva con due pagine: Spesa (sinistra) e Da fare (destra).
 *
 * L'intestazione fissa contiene il titolo della pagina corrente e le frecce
 * sempre annunciate da TalkBack. Il pager non intercetta lo swipe sulle righe:
 * lì il gesto resta quello del cestino. Lo swipe cambia pagina solo se inizia
 * sull'intestazione, su un'intestazione di gruppo o su uno spazio non occupato
 * da righe (AD-8).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ActiveListScreen(
    viewModel: ActiveListViewModel,
    voiceViewModel: VoiceBottomSheetViewModel,
    voiceConfirmationViewModel: VoiceConfirmationViewModel,
    onEvent: (UiEvent) -> Unit,
    // Iniettabile nei test; in produzione risolto da Koin.
    voiceGateway: it.togo.app.data.voice.AndroidVoiceRecognitionGateway =
        org.koin.compose.koinInject(),
    voiceAssistantViewModel: VoiceAssistantViewModel? = null,
) {
    val uiState by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    // Traccia se lo snackbar ha il focus di accessibilità: usata dal timer di
    // auto-dimissione dello snackbar undo azione (pausa su focus/hover).
    var snackbarFocused by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    // Un solo punto di visualizzazione per il checkout: la snackbar passa
    // dall'host Material invece di essere composta nel contenuto. Evita due
    // testi sovrapposti nella stessa posizione (vedi segnalazione 22/10).
    LaunchedEffect(uiState.checkoutSnackbarCounter, uiState.checkoutSnackbarMessage) {
        val checkoutMessage = uiState.checkoutSnackbarMessage ?: return@LaunchedEffect
        val result = snackbarHostState.showSnackbar(
            message = checkoutMessage,
            actionLabel = if (uiState.checkedItemsForUndo.isNotEmpty()) "Annulla" else null,
            duration = SnackbarDuration.Indefinite,
        )
        if (result == SnackbarResult.ActionPerformed) {
            onEvent(UiEvent.UndoCheckout)
        } else {
            viewModel.clearCheckoutSnackbar()
        }
    }

    /**
     * Snackbar undo per eliminazione di una singola voce prodotto.
     */
    LaunchedEffect(uiState.itemDeleteUndoCounter, uiState.itemDeleteUndoMessage) {
        val message = uiState.itemDeleteUndoMessage ?: return@LaunchedEffect
        var finished = false

        launch {
            var elapsed = 0L
            while (!finished && elapsed < 10000) {
                delay(200)
                if (!snackbarFocused) elapsed += 200
            }
            if (!finished) {
                finished = true
                snackbarHostState.currentSnackbarData?.dismiss()
                viewModel.clearItemUndoSnackbar()
            }
        }

        val result = snackbarHostState.showSnackbar(
            message = message,
            actionLabel = "Annulla",
            duration = SnackbarDuration.Indefinite,
        )

        finished = true
        if (result == SnackbarResult.ActionPerformed) {
            onEvent(UiEvent.UndoDelete)
        }
        viewModel.clearItemUndoSnackbar()
    }

    /**
     * Snackbar undo per eliminazione di una singola azione.
     *
     * Durata ≥10 s, pausa su focus/hover (il timer si ferma mentre lo snackbar
     * ha il focus di accessibilità), live region educata e tasto "Annulla"
     * con touch target ≥48dp.
     */
    LaunchedEffect(uiState.actionDeleteUndoCounter, uiState.actionDeleteUndoMessage) {
        val message = uiState.actionDeleteUndoMessage ?: return@LaunchedEffect
        var finished = false

        // Auto-dimissione dopo 10 secondi. Il timer non avanza mentre lo
        // snackbar ha il focus di accessibilità (TalkBack esplora il
        // messaggio o il tasto Annulla), così l'utente ha sempre almeno
        // 10 s per annullare l'eliminazione.
        launch {
            var elapsed = 0L
            while (!finished && elapsed < 10000) {
                delay(200)
                if (!snackbarFocused) elapsed += 200
            }
            if (!finished) {
                finished = true
                snackbarHostState.currentSnackbarData?.dismiss()
                viewModel.clearActionUndoSnackbar()
            }
        }

        val result = snackbarHostState.showSnackbar(
            message = message,
            actionLabel = "Annulla",
            duration = SnackbarDuration.Indefinite,
        )

        finished = true
        if (result == SnackbarResult.ActionPerformed) {
            onEvent(UiEvent.UndoDeleteAction)
        }
        viewModel.clearActionUndoSnackbar()
    }

    val colors = togoColors()
    val typography = togoTypography()
    val tokens = componentTokens()

    val voiceUiState by voiceViewModel.uiState.collectAsState()
    val voiceConfirmationUiState by voiceConfirmationViewModel.uiState.collectAsState()
    val assistantUiState by (voiceAssistantViewModel?.uiState?.collectAsState()
        ?: remember { mutableStateOf(VoiceAssistantUiState()) })
    val voicePrefillRequest by viewModel.voicePrefillRequest.collectAsState()

    val context = LocalContext.current
    var emptyShareToast by remember { mutableStateOf<Toast?>(null) }
    DisposableEffect(Unit) {
        onDispose { emptyShareToast?.cancel() }
    }
    var showAddItemSheet by remember { mutableStateOf(false) }
    var editingItem by remember { mutableStateOf<ShoppingItem?>(null) }
    // Comando vocale da precompilare nella sheet di aggiunta. Null per
    // l'aggiunta manuale o la modifica di una voce esistente.
    var voicePrefill by remember { mutableStateOf<ParsedCommand?>(null) }
    var openNewProductFormFromVoice by remember { mutableStateOf(false) }

    // Foglio azione "Cose da fare" (Story 8.5): aperto dal FAB (+) sulla
    // pagina Da fare; lo stato è locale perché il foglio è legato alla UI.
    var showActionSheet by remember { mutableStateOf(false) }
    var editingAction by remember { mutableStateOf<ActionItem?>(null) }
    // Errore inline mostrato nel foglio (es. "Azione già presente"). Il foglio
    // resta aperto e i valori inseriti dall'utente sono conservati.
    var sheetError by remember { mutableStateOf<String?>(null) }
    var isActionSaving by remember { mutableStateOf(false) }
    var showShareDialog by remember { mutableStateOf(false) }

    // Handoff diretto a NewProductForm quando l'assistente non trova il prodotto in catalogo.
    LaunchedEffect(voiceAssistantViewModel) {
        val assistant = voiceAssistantViewModel ?: return@LaunchedEffect
        assistant.manualHandoff.collect { handoff ->
            voicePrefill = handoff.command
            openNewProductFormFromVoice = handoff.openNewProductForm
            showAddItemSheet = true
        }
    }

    // Se il comando confermato non è univoco, il ViewModel chiede di aprire la
    // scheda di aggiunta precompilata. I comandi univoci vengono invece inseriti
    // direttamente in lista.
    LaunchedEffect(voicePrefillRequest) {
        val request = voicePrefillRequest ?: return@LaunchedEffect
        voicePrefill = request
        openNewProductFormFromVoice = false
        showAddItemSheet = true
        viewModel.consumeVoicePrefillRequest()
    }

    // Richiesta runtime permesso RECORD_AUDIO per il riconoscimento vocale
    val audioPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            if (voiceAssistantViewModel != null) {
                voiceAssistantViewModel.startSession()
            } else {
                voiceViewModel.startListening()
            }
        } else {
            val activity = context.findActivity()
            val permanentlyDenied = activity != null &&
                !ActivityCompat.shouldShowRequestPermissionRationale(
                    activity,
                    Manifest.permission.RECORD_AUDIO,
                )
            scope.launch {
                val result = snackbarHostState.showSnackbar(
                    message = if (permanentlyDenied) {
                        "Permesso microfono negato. Abilitalo nelle impostazioni."
                    } else {
                        "Permesso microfono necessario per usare il comando vocale"
                    },
                    actionLabel = if (permanentlyDenied) "Impostazioni" else null,
                    withDismissAction = permanentlyDenied,
                )
                if (permanentlyDenied && result == SnackbarResult.ActionPerformed) {
                    context.startActivity(appSettingsIntent(context.packageName))
                }
            }
        }
    }

    // Launcher per il risultato del riconoscimento vocale del sistema
    val speechLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        voiceGateway.onActivityResult(result.resultCode, result.data)
    }
    DisposableEffect(voiceGateway) {
        voiceGateway.registerLauncher(speechLauncher)
        onDispose { voiceGateway.unregisterLauncher() }
    }

    // Lambda condivisa: avvia ascolto con controllo permesso
    val startVoiceWithPermission: () -> Unit = {
        val granted = ContextCompat.checkSelfPermission(
            context, Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            if (voiceAssistantViewModel != null) {
                voiceAssistantViewModel.startSession()
            } else {
                voiceViewModel.startListening()
            }
        } else {
            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    if (showAddItemSheet || editingItem != null) {
        AddItemBottomSheet(
            onDismiss = {
                showAddItemSheet = false
                editingItem = null
                voicePrefill = null
                openNewProductFormFromVoice = false
            },
            editItem = editingItem,
            initialVoiceCommand = voicePrefill,
            initialOpenNewProductForm = openNewProductFormFromVoice,
        )
    }

    if (showActionSheet) {
        ActionSheet(
            onDismiss = {
                if (!isActionSaving) {
                    showActionSheet = false
                    editingAction = null
                    sheetError = null
                }
            },
            editingAction = editingAction,
            errorMessage = sheetError,
            isSaving = isActionSaving,
            onConfirm = { text, actionScope, urgency ->
                if (isActionSaving) return@ActionSheet
                isActionSaving = true
                scope.launch {
                    try {
                        val action = editingAction
                        val result = if (action != null) {
                            viewModel.updateAction(action, text, actionScope, urgency)
                        } else {
                            viewModel.addAction(text, actionScope, urgency)
                        }
                        when (result) {
                            is ActionMutationResult.Success -> {
                                showActionSheet = false
                                editingAction = null
                                sheetError = null
                            }
                            ActionMutationResult.Duplicate -> {
                                sheetError = "Azione già presente"
                            }
                            is ActionMutationResult.Invalid -> {
                                sheetError = result.message
                            }
                            ActionMutationResult.NotEditable -> {
                                sheetError = "Le azioni completate non sono modificabili."
                            }
                        }
                    } finally {
                        isActionSaving = false
                    }
                }
            },
        )
    }

    DisposableEffect(voiceViewModel, voiceConfirmationViewModel) {
        voiceViewModel.onTextConfirmed = { text ->
            // La conferma del testo grezzo apre il riepilogo strutturato:
            // l'utente vede prodotto, variante e quantità prima di toccare
            // la lista.
            voiceConfirmationViewModel.showForRecognition(text)
        }
        onDispose {
            voiceViewModel.onTextConfirmed = null
        }
    }

    DisposableEffect(voiceConfirmationViewModel, viewModel) {
        voiceConfirmationViewModel.onCommandConfirmed = { command ->
            // Conferma esplicita: se il comando è univoco la voce entra subito
            // in lista, senza riaprire il form e senza chiedere una seconda
            // conferma. In caso ambiguo il ViewModel emette voicePrefillRequest.
            viewModel.addVoiceCommand(command)
        }
        onDispose {
            voiceConfirmationViewModel.onCommandConfirmed = null
        }
    }

    if (voiceAssistantViewModel != null) {
        VoiceAssistantSheet(
            uiState = assistantUiState,
            onToggleMute = voiceAssistantViewModel::toggleMute,
            onCandidateSelected = voiceAssistantViewModel::onCandidateSelected,
            onQuickReply = voiceAssistantViewModel::onQuickReply,
            onSkipStep = voiceAssistantViewModel::onSkipStep,
            onFinishOrConfirm = voiceAssistantViewModel::onFinishOrConfirm,
            onDuplicateOptionSelected = voiceAssistantViewModel::onDuplicateOptionSelected,
            onRetryListening = voiceAssistantViewModel::onRetryListening,
            onOpenManualInput = voiceAssistantViewModel::onOpenManualInput,
            onCancel = voiceAssistantViewModel::onCancel,
        )
    } else {
        VoiceBottomSheet(
            uiState = voiceUiState,
            onEdit = { newText -> voiceViewModel.editText(newText) },
            onConfirm = { voiceViewModel.confirm() },
            onRetry = { voiceViewModel.retry() },
            onCancel = { voiceViewModel.cancel() },
            onDismiss = { voiceViewModel.cancel() },
        )

        VoiceConfirmationSheet(
            uiState = voiceConfirmationUiState,
            onConfirm = { voiceConfirmationViewModel.confirm() },
            onEdit = { newText -> voiceConfirmationViewModel.editText(newText) },
            onCancel = { voiceConfirmationViewModel.cancel() },
            onDismiss = { voiceConfirmationViewModel.cancel() },
        )
    }

    // La pagina corrente vive nel ViewModel: qui la si riflette solo sul pager.
    val page = uiState.currentPage
    val pagerState = rememberActiveListPagerState(page)
    val scrollStates = rememberActiveListScrollStates()

    // Lo swipe non è gestito dal pager (userScrollEnabled = false): viene
    // riconosciuto solo dalle zone che possono cambiare pagina. Con due sole
    // pagine qualsiasi direzione porta all'altra pagina.
    val pagerSwipeModifier = rememberPagerSwipeModifier(
        onSwipe = { onEvent(UiEvent.SelectPage(page.other())) },
    )

    val shareList: () -> Unit = {
        TogoLog.d("TopBar: tap su Condividi")
        // Feedback immediato senza accodarsi agli snackbar di undo o rimuoverli.
        // Tap ripetuti sostituiscono il Toast precedente.
        emptyShareToast?.cancel()
        emptyShareToast = null
        if (uiState.activeCount == 0 && uiState.activeActionsCount == 0) {
            emptyShareToast = Toast.makeText(context, "Non c'è nulla da condividere", Toast.LENGTH_SHORT).also {
                it.show()
            }
        } else {
            showShareDialog = true
        }
    }

    if (showShareDialog) {
        ShareSelectionDialog(
            page = page,
            shoppingCount = uiState.activeCount,
            actionsCount = uiState.activeActionsCount,
            onDismiss = { showShareDialog = false },
            onShare = { selection ->
                showShareDialog = false
                scope.launch {
                    val selectedPartIntent = when (selection) {
                        ShareSelection.SHOPPING -> viewModel.shareListIntent()
                        ShareSelection.ACTIONS -> viewModel.shareListIntent(ShareListUseCase.Part.ACTIONS)
                        ShareSelection.BOTH -> viewModel.shareListIntent()
                    }
                    val selectedPartText = selectedPartIntent?.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
                    val shoppingText = if (selection == ShareSelection.ACTIONS) "" else selectedPartText
                    val actionsText = if (selection == ShareSelection.ACTIONS) {
                        selectedPartText
                    } else {
                        buildSharedActionsText(uiState.actions)
                    }
                    val intent = buildShareIntent(
                        selection = selection,
                        shoppingText = shoppingText,
                        actionsText = actionsText,
                    )
                    val activity = context.findActivity()
                    when {
                        intent.getStringExtra(Intent.EXTRA_TEXT).isNullOrBlank() -> {
                            TogoLog.w("Condividi: nessun contenuto attivo da condividere")
                            snackbarHostState.showSnackbar("Nessun contenuto da condividere")
                        }

                        activity == null -> {
                            TogoLog.w("Condividi: context senza Activity, chooser non avviato")
                            snackbarHostState.showSnackbar("Impossibile aprire la condivisione")
                        }

                        else -> {
                            TogoLog.d("Condividi: apertura chooser di sistema")
                            activity.startActivity(
                                Intent.createChooser(
                                    intent,
                                    "Condividi lista spesa",
                                )
                            )
                        }
                    }
                }
            },
        )
    }

    Scaffold(
        topBar = {
            ActiveListHeader(
                page = page,
                activeCount = uiState.activeCount,
                activeActionsCount = uiState.activeActionsCount,
                swipeModifier = pagerSwipeModifier,
                onEvent = onEvent,
                onShare = shareList,
            )
        },
        floatingActionButton = {
            // Il FAB è contestuale: sulla pagina Spesa aggiunge una voce della
            // spesa, sulla pagina Da fare apre il foglio azione (Story 8.5).
            when (page) {
                ActiveListPage.SHOPPING -> {
                    Box(
                        modifier = Modifier
                            .padding(16.dp),
                    ) {
                        Column(
                            modifier = Modifier
                                .focusGroup()
                                .semantics {
                                    isTraversalGroup = true
                                    traversalIndex = 2f
                                },
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            horizontalAlignment = Alignment.End,
                        ) {
                            VoiceFab(
                                state = if (voiceAssistantViewModel != null) {
                                    when {
                                        assistantUiState.recognitionState.isListening -> VoiceRecognitionState.Listening
                                        assistantUiState.recognitionState is VoiceRecognitionState.Processing -> VoiceRecognitionState.Processing
                                        assistantUiState.snapshot.step is VoiceDialogStep.RetryPaused -> VoiceRecognitionState.Error(ErrorCode.UNKNOWN, "")
                                        assistantUiState.snapshot.step is VoiceDialogStep.CompletedSaved -> VoiceRecognitionState.Result("")
                                        else -> VoiceRecognitionState.Idle
                                    }
                                } else {
                                    when {
                                        voiceUiState is it.togo.app.presentation.voice.VoiceBottomSheetUiState.Listening -> VoiceRecognitionState.Listening
                                        voiceUiState is it.togo.app.presentation.voice.VoiceBottomSheetUiState.Processing -> VoiceRecognitionState.Processing
                                        voiceUiState is it.togo.app.presentation.voice.VoiceBottomSheetUiState.Ready -> VoiceRecognitionState.Result("")
                                        voiceUiState is it.togo.app.presentation.voice.VoiceBottomSheetUiState.Error -> VoiceRecognitionState.Error(ErrorCode.UNKNOWN, "")
                                        else -> VoiceRecognitionState.Idle
                                    }
                                },
                                onClick = {
                                    if (voiceAssistantViewModel != null) {
                                        if (assistantUiState.isVisible &&
                                            assistantUiState.recognitionState.isListening
                                        ) {
                                            voiceAssistantViewModel.onCancel()
                                        } else {
                                            startVoiceWithPermission()
                                        }
                                    } else if (voiceUiState is it.togo.app.presentation.voice.VoiceBottomSheetUiState.Listening) {
                                        voiceViewModel.cancel()
                                    } else {
                                        startVoiceWithPermission()
                                    }
                                },
                            )

                            FloatingActionButton(
                                onClick = {
                                    voicePrefill = null
                                    openNewProductFormFromVoice = false
                                    showAddItemSheet = true
                                },
                                containerColor = colors.accentAction,
                                contentColor = colors.inkInverse,
                                shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
                                modifier = Modifier.focusGroup(),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Add,
                                    contentDescription = "Aggiungi voce",
                                    tint = colors.inkInverse,
                                )
                            }
                        }
                    }
                }

                ActiveListPage.ACTIONS -> FloatingActionButton(
                    onClick = {
                        voicePrefill = null
                        sheetError = null
                        showActionSheet = true
                    },
                    containerColor = colors.accentAction,
                    contentColor = colors.inkInverse,
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .focusGroup()
                        .semantics {
                            isTraversalGroup = true
                            traversalIndex = 2f
                        },
                ) {
                    Icon(
                        imageVector = Icons.Filled.Add,
                        contentDescription = "Aggiungi azione",
                        tint = colors.inkInverse,
                    )
                }
            }
        },
        floatingActionButtonPosition = androidx.compose.material3.FabPosition.End,
        snackbarHost = {
            SnackbarHost(snackbarHostState) { data ->
                val actionLabel = data.visuals.actionLabel
                Box(
                    modifier = Modifier
                        .semantics(mergeDescendants = true) {
                            // Live region educata: l'annuncio non interrompe
                            // l'utente, viene letto al prossimo passaggio.
                            liveRegion = LiveRegionMode.Polite
                        }
                        .onFocusChanged { snackbarFocused = it.isFocused },
                ) {
                    Snackbar(
                        action = if (actionLabel != null) {
                            {
                                TextButton(
                                    onClick = { data.performAction() },
                                    modifier = Modifier.sizeIn(
                                        minWidth = 48.dp,
                                        minHeight = 48.dp,
                                    ),
                                    colors = ButtonDefaults.textButtonColors(
                                        contentColor = tokens.snackbar.action,
                                    ),
                                ) {
                                    Text(actionLabel)
                                }
                            }
                        } else {
                            null
                        },
                        dismissAction = if (data.visuals.withDismissAction) {
                            {
                                IconButton(onClick = { data.dismiss() }) {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = "Chiudi",
                                    )
                                }
                            }
                        } else {
                            null
                        },
                        containerColor = tokens.snackbar.container,
                        contentColor = tokens.snackbar.content,
                    ) {
                        Text(data.visuals.message, style = typography.itemMeta)
                    }
                }
            }
        },
        content = { innerPadding ->
            ActiveListPager(
                state = pagerState,
                modifier = Modifier
                    .padding(innerPadding)
                    .fillMaxSize(),
            ) { page ->
                when (page) {
                    ActiveListPage.SHOPPING -> ShoppingPage(
                        uiState = uiState,
                        listState = scrollStates.shopping,
                        pagerSwipeModifier = pagerSwipeModifier,
                        onEvent = onEvent,
                        onAddManual = {
                            voicePrefill = null
                            showAddItemSheet = true
                        },
                        onVoice = startVoiceWithPermission,
                        onEdit = { item ->
                            voicePrefill = null
                            editingItem = item
                        },
                    )

                    ActiveListPage.ACTIONS -> ActionsPage(
                        uiState = uiState,
                        listState = scrollStates.actions,
                        pagerSwipeModifier = pagerSwipeModifier,
                        onEvent = onEvent,
                        onEditAction = { action ->
                            voicePrefill = null
                            sheetError = null
                            editingAction = action
                            showActionSheet = true
                        },
                    )
                }
            }
        },
    )
}

internal data class ActiveListScrollStates(
    val shopping: LazyListState,
    val actions: LazyListState,
)

@Composable
internal fun rememberActiveListScrollStates(): ActiveListScrollStates = ActiveListScrollStates(
    shopping = rememberLazyListState(),
    actions = rememberLazyListState(),
)

@Composable
internal fun rememberActiveListPagerState(currentPage: ActiveListPage): PagerState {
    val currentPageIndex = ActiveListPage.pagerPages.indexOf(currentPage)
    val pagerState = rememberPagerState(
        initialPage = currentPageIndex,
        pageCount = { ActiveListPage.pagerPages.size },
    )
    LaunchedEffect(currentPageIndex) {
        pagerState.animateScrollToPage(currentPageIndex)
    }
    return pagerState
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ActiveListPager(
    state: PagerState,
    modifier: Modifier = Modifier,
    pageContent: @Composable (ActiveListPage) -> Unit,
) {
    HorizontalPager(
        state = state,
        modifier = modifier,
        // Lo swipe di pagina è gestito dalle zone abilitate; sulle righe il
        // gesto orizzontale conserva l'azione di eliminazione.
        userScrollEnabled = false,
        key = { index -> ActiveListPage.pagerPages[index].name },
    ) { index ->
        pageContent(ActiveListPage.pagerPages[index])
    }
}

/** Intestazione fissa: titolo dinamico, frecce e azioni globali. */
@Composable
internal fun ActiveListHeader(
    page: ActiveListPage,
    activeCount: Int,
    activeActionsCount: Int,
    swipeModifier: Modifier,
    onEvent: (UiEvent) -> Unit,
    onShare: () -> Unit,
) {
    val tokens = componentTokens()
    val count = if (page == ActiveListPage.SHOPPING) activeCount else activeActionsCount

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(tokens.appBar.background)
            .drawBehind {
                val borderWidth = tokens.appBar.borderBottomWidth.toPx()
                drawLine(
                    color = tokens.appBar.borderBottomColor,
                    start = androidx.compose.ui.geometry.Offset(0f, size.height - borderWidth / 2),
                    end = androidx.compose.ui.geometry.Offset(size.width, size.height - borderWidth / 2),
                    strokeWidth = borderWidth,
                )
            }
            .windowInsetsPadding(WindowInsets.statusBars)
            .heightIn(min = tokens.appBar.height)
            .testTag("active_list_header")
            .focusGroup()
            .semantics {
                isTraversalGroup = true
                traversalIndex = 0f
            }
            .then(swipeModifier)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.width(96.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (page == ActiveListPage.SHOPPING) {
                IconButton(
                    onClick = {
                        TogoLog.d("TopBar: tap su Cronologia")
                        onEvent(UiEvent.NavigateToHistory)
                    },
                ) {
                    Icon(Icons.Filled.History, contentDescription = "Storico")
                }
            }
        }

        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = {
                    if (page == ActiveListPage.ACTIONS) {
                        onEvent(UiEvent.SelectPage(ActiveListPage.SHOPPING))
                    }
                },
                modifier = if (page == ActiveListPage.SHOPPING) {
                    Modifier
                        .alpha(0.38f)
                        .semantics {
                            disabled()
                            stateDescription = "Non disponibile"
                        }
                } else {
                    Modifier.semantics { stateDescription = "Disponibile" }
                },
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Torna a Spesa",
                )
            }
            Text(
                text = "${page.label} ($count)",
                style = togoTypography().pageTitle,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .weight(1f)
                    .semantics { liveRegion = LiveRegionMode.Polite },
            )
            IconButton(
                onClick = {
                    if (page == ActiveListPage.SHOPPING) {
                        onEvent(UiEvent.SelectPage(ActiveListPage.ACTIONS))
                    }
                },
                modifier = if (page == ActiveListPage.ACTIONS) {
                    Modifier
                        .alpha(0.38f)
                        .semantics {
                            disabled()
                            stateDescription = "Non disponibile"
                        }
                } else {
                    Modifier.semantics { stateDescription = "Disponibile" }
                },
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                    contentDescription = "Vai a Da fare",
                )
            }
        }

        Row(
            modifier = Modifier.width(96.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onShare) {
                Icon(Icons.Filled.Share, contentDescription = "Condividi lista")
            }
            IconButton(onClick = { onEvent(UiEvent.NavigateToSettings) }) {
                Icon(Icons.Filled.Settings, contentDescription = "Impostazioni")
            }
        }
    }
}

/** Pagina Spesa: contenuto invariato rispetto alla lista a pagina singola. */
@Composable
internal fun ShoppingPage(
    uiState: ActiveListUiState,
    listState: LazyListState = rememberLazyListState(),
    pagerSwipeModifier: Modifier,
    onEvent: (UiEvent) -> Unit,
    onAddManual: () -> Unit,
    onVoice: () -> Unit,
    onEdit: (ShoppingItem) -> Unit,
) {
    val colors = togoColors()
    val typography = togoTypography()
    val spacing = togoSpacing()
    val tokens = componentTokens()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .focusGroup()
            .semantics {
                isTraversalGroup = true
                traversalIndex = 1f
            }
            .testTag("shopping_page")
            .then(pagerSwipeModifier),
        verticalArrangement = Arrangement.spacedBy(spacing.space2),
    ) {
        if (uiState.error != null) {
            Text(
                text = uiState.error.orEmpty(),
                style = typography.itemMeta,
                color = colors.warningInk,
                modifier = Modifier.padding(spacing.space4),
            )
        } else if (uiState.activeGroups.isEmpty() && !uiState.hasCheckedItems) {
            EmptyState(
                onAddManual = onAddManual,
                onVoice = onVoice,
                colors = colors,
                typography = typography,
                spacing = spacing,
            )
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    // Un solo gruppo di traversal: contenuto attivo, sezione Presi
                    // e relativi controlli restano prima del FAB.
                    .focusGroup()
                    .semantics {
                        isTraversalGroup = true
                        traversalIndex = 0f
                    },
                verticalArrangement = Arrangement.spacedBy(spacing.space2),
            ) {
                items(uiState.activeGroups, key = { group -> group.level1.id.toString() }) { group ->
                    CategorySection(
                        group = group,
                        productNames = uiState.productNames,
                        categoryLabels = uiState.categoryLabels,
                        itemCategoryLabels = uiState.itemCategoryLabels,
                        onCheckOff = { itemId, checked -> onEvent(UiEvent.CheckOff(itemId, checked)) },
                        onEdit = onEdit,
                        onDelete = { itemId -> onEvent(UiEvent.DeleteItem(itemId)) },
                        colors = colors,
                        typography = typography,
                        spacing = spacing,
                        tokens = tokens,
                    )
                    Spacer(modifier = Modifier.padding(spacing.space3))
                }

                if (uiState.hasCheckedItems) {
                    item {
                        PresiSection(
                            items = uiState.checkedItems,
                            productNames = uiState.productNames,
                            categoryLabels = uiState.categoryLabels,
                            itemCategoryLabels = uiState.itemCategoryLabels,
                            onUncheck = { itemId -> onEvent(UiEvent.CheckOff(itemId, false)) },
                            onCheckout = { onEvent(UiEvent.Checkout) },
                            colors = colors,
                            typography = typography,
                            spacing = spacing,
                            tokens = tokens,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Pagina Da fare (storie 8.3/8.4).
 *
 * Le azioni attive sono raggruppate per ambito e ordinate per urgenza e
 * alfabeticamente. Ogni riga è una [ActionRow]: checkbox a sinistra, testo al
 * centro, badge urgenza e ambito sotto il testo, accento verticale. Le azioni
 * non sono prodotti: nessun badge quantità, marca, variante o unità.
 */
@Composable
internal fun ActionsPage(
    uiState: ActiveListUiState,
    listState: LazyListState = rememberLazyListState(),
    pagerSwipeModifier: Modifier,
    onEvent: (UiEvent) -> Unit,
    onEditAction: (ActionItem) -> Unit,
) {
    val colors = togoColors()
    val typography = togoTypography()
    val spacing = togoSpacing()
    val tokens = componentTokens()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .focusGroup()
            .semantics {
                isTraversalGroup = true
                traversalIndex = 1f
            }
            .testTag("actions_page")
            .then(pagerSwipeModifier),
        contentAlignment = Alignment.Center,
    ) {
        if (uiState.actions.isEmpty() && uiState.checkedActions.isEmpty()) {
            Text(
                text = "Nessuna azione da fare",
                style = typography.itemName,
                color = colors.inkSecondary,
                modifier = Modifier.padding(spacing.space4),
            )
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(vertical = spacing.space2)
                    .focusGroup()
                    .semantics {
                        isTraversalGroup = true
                        traversalIndex = 0f
                    }
                    .testTag("actions_list"),
                verticalArrangement = Arrangement.spacedBy(spacing.space2),
            ) {
                uiState.actionGroups.forEach { group ->
                    // L'ambito è un header; l'urgenza resta un criterio di
                    // ordinamento e vive nel badge della riga.
                    item(key = "action_scope_${group.scope.name}") {
                        Text(
                            text = "${group.scope.label} (${group.actions.size})",
                            style = typography.sectionHeader,
                            color = colors.inkPrimary,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(
                                    horizontal = spacing.space2,
                                    vertical = spacing.space1,
                                )
                                .testTag("action_scope_header_${group.scope.name}"),
                        )
                    }

                    items(
                        items = group.actions,
                        key = { action -> action.id },
                    ) { action ->
                        ActionRow(
                            action = action,
                            onCheckChange = { checked ->
                                onEvent(UiEvent.CheckOff(action.id, checked))
                            },
                            onClick = { onEditAction(action) },
                            onDelete = { onEvent(UiEvent.DeleteAction(action.id)) },
                            rowActionDescription = "Doppio tocco per modificare.",
                        )
                    }
                }

                // Sezione "Fatte" in fondo: le azioni spuntate restano visibili
                // e barrate, dalla più recente; si possono solo deselezionare.
                // L'item resta composto anche con N = 0 (senza emettere nodi):
                // così la sezione può ripartire espansa quando ricompare.
                item(key = "fatto_section") {
                    FatteSection(
                        items = uiState.checkedActions,
                        onUncheck = { actionId ->
                            onEvent(UiEvent.CheckOff(actionId, false))
                        },
                        // La conferma attiva la cancellazione definitiva nel repository.
                        onConclude = { onEvent(UiEvent.ConcludeActions) },
                        colors = colors,
                        typography = typography,
                        spacing = spacing,
                        tokens = tokens,
                    )
                }
            }
        }
    }
}

/**
 * Riconosce uno swipe orizzontale in una zona che può cambiare pagina.
 *
 * Il pager ha `userScrollEnabled = false`: questo modificatore è applicato solo
 * alla pagina (intestazione, intestazioni di gruppo e spazi non occupati da
 * righe). Le righe attive consumano il drag prima che arrivi qui, quindi il loro
 * swipe resta il gesto del cestino (AD-8).
 */
@Composable
internal fun rememberPagerSwipeModifier(onSwipe: () -> Unit): Modifier {
    // La lambda viene aggiornata senza riavviare il gesto: una ricomposizione
    // durante il drag non deve cancellare lo swipe in corso.
    val currentOnSwipe by rememberUpdatedState(onSwipe)
    return remember {
        Modifier.pointerInput(Unit) {
            val threshold = 48.dp.toPx()
            var totalDrag = 0f
            detectHorizontalDragGestures(
                onDragStart = { totalDrag = 0f },
                onHorizontalDrag = { change, dragAmount ->
                    change.consume()
                    totalDrag += dragAmount
                },
                onDragEnd = {
                    if (abs(totalDrag) >= threshold) currentOnSwipe()
                    totalDrag = 0f
                },
                onDragCancel = { totalDrag = 0f },
            )
        }
    }
}

/** Intent verso i dettagli dell'app, usato quando il permesso è negato per sempre. */
internal fun appSettingsIntent(packageName: String): Intent = Intent(
    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
    Uri.parse("package:$packageName"),
)

/** Risale al Context dell'Activity per la rationale del permesso. */
private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
