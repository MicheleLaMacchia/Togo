package it.togo.app.presentation.voice

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import it.togo.app.domain.model.CanonicalProduct
import it.togo.app.domain.model.CategorySuggestion
import it.togo.app.domain.model.ResolutionOption
import it.togo.app.domain.model.quantityLabel
import it.togo.app.domain.voice.VoiceDialogSnapshot
import it.togo.app.domain.voice.VoiceDialogStep
import it.togo.app.domain.voice.VoiceRecognitionState
import it.togo.app.presentation.components.dialogAccessibilityModifier
import it.togo.app.ui.theme.SHEET_SCRIM_ALPHA
import it.togo.app.ui.theme.TogoColorScheme
import it.togo.app.ui.theme.TogoColorTokens
import it.togo.app.ui.theme.TogoSpacingTokens
import it.togo.app.ui.theme.TogoTypographyTokens
import it.togo.app.ui.theme.togoColors
import it.togo.app.ui.theme.togoSpacing
import it.togo.app.ui.theme.togoTypographyTokens

/**
 * Unico bottom sheet conversazionale dell'assistente vocale Togo.
 *
 * Mostra in tempo reale stato microfono/TTS, domanda corrente, trascrizione
 * parziale, riepilogo incrementale del prodotto in bozza e controlli touch
 * contestuali e di emergenza.
 *
 * Design System: 100% token TogoTheme.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun VoiceAssistantSheet(
    uiState: VoiceAssistantUiState,
    onToggleMute: () -> Unit,
    onCandidateSelected: (CanonicalProduct) -> Unit,
    onQuickReply: (String) -> Unit,
    onSkipStep: () -> Unit,
    onFinishOrConfirm: () -> Unit,
    onDuplicateOptionSelected: (ResolutionOption) -> Unit,
    onRetryListening: () -> Unit,
    onOpenManualInput: () -> Unit,
    onCancel: () -> Unit,
    onCategorySelected: (CategorySuggestion) -> Unit = {},
    onCategoryParked: (Boolean) -> Unit = {},
) {
    if (!uiState.isVisible) return

    val colors = togoColors()
    val typography = togoTypographyTokens()
    val spacing = togoSpacing()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onCancel,
        sheetState = sheetState,
        containerColor = colors.surfaceBase,
        scrimColor = colors.scrim.copy(alpha = SHEET_SCRIM_ALPHA),
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(dialogAccessibilityModifier("Assistente vocale"))
                .verticalScroll(rememberScrollState())
                .padding(horizontal = spacing.space4)
                .padding(bottom = spacing.space5),
            verticalArrangement = Arrangement.spacedBy(spacing.space3),
        ) {
            HeaderRow(
                uiState = uiState,
                colors = colors,
                typography = typography,
                onToggleMute = onToggleMute,
                onCancel = onCancel,
            )

            PromptAndTranscriptCard(
                uiState = uiState,
                colors = colors,
                typography = typography,
                spacing = spacing,
            )

            DraftChipsSection(
                snapshot = uiState.snapshot,
                colors = colors,
                typography = typography,
                spacing = spacing,
            )

            StepContextualControls(
                snapshot = uiState.snapshot,
                colors = colors,
                typography = typography,
                spacing = spacing,
                onCandidateSelected = onCandidateSelected,
                onCategorySelected = onCategorySelected,
                onCategoryParked = onCategoryParked,
                onQuickReply = onQuickReply,
                onFinishOrConfirm = onFinishOrConfirm,
                onDuplicateOptionSelected = onDuplicateOptionSelected,
                onRetryListening = onRetryListening,
                onOpenManualInput = onOpenManualInput,
                onCancel = onCancel,
            )

            EmergencyAndNavigationControls(
                uiState = uiState,
                colors = colors,
                typography = typography,
                spacing = spacing,
                onSkipStep = onSkipStep,
                onFinishOrConfirm = onFinishOrConfirm,
                onRetryListening = onRetryListening,
                onOpenManualInput = onOpenManualInput,
                onCancel = onCancel,
            )
        }
    }
}

@Composable
private fun HeaderRow(
    uiState: VoiceAssistantUiState,
    colors: TogoColorScheme,
    typography: TogoTypographyTokens,
    onToggleMute: () -> Unit,
    onCancel: () -> Unit,
) {
    val isListening = uiState.recognitionState.isListening
    val isProcessing = uiState.recognitionState is VoiceRecognitionState.Processing
    val isPaused = uiState.snapshot.step is VoiceDialogStep.RetryPaused
    val isSaved = uiState.snapshot.step is VoiceDialogStep.CompletedSaved

    val pulseScale by animateFloatAsState(
        targetValue = if (isListening) 1.12f else 1.0f,
        label = "assistantMicScale",
    )

    val badgeColor = when {
        isSaved -> colors.accentSuccess
        isListening -> colors.accentWarning
        isPaused -> colors.accentWarning
        uiState.isSpeaking -> colors.accentHighlight
        else -> colors.accentAction
    }
    val onBadgeColor = when {
        isSaved || isListening || isPaused -> TogoColorTokens.OnAccent
        else -> colors.inkInverse
    }

    val statusText = when {
        uiState.completionMessage != null -> uiState.completionMessage
        uiState.isSpeaking -> "Assistente sta parlando..."
        isListening -> "In ascolto..."
        isProcessing -> "Elaborazione..."
        isPaused -> "In attesa di azione"
        else -> "Pronto"
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.weight(1f),
        ) {
            Surface(
                modifier = Modifier
                    .size(44.dp)
                    .scale(if (isListening) pulseScale else 1.0f),
                shape = CircleShape,
                color = badgeColor,
            ) {
                androidx.compose.foundation.layout.Box(contentAlignment = Alignment.Center) {
                    when {
                        isProcessing -> CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            color = onBadgeColor,
                            strokeWidth = 2.dp,
                        )
                        isSaved -> Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = null,
                            tint = onBadgeColor,
                        )
                        isPaused -> Icon(
                            imageVector = Icons.Filled.MicOff,
                            contentDescription = null,
                            tint = onBadgeColor,
                        )
                        else -> Icon(
                            imageVector = Icons.Filled.Mic,
                            contentDescription = null,
                            tint = onBadgeColor,
                        )
                    }
                }
            }

            Column {
                Text(
                    text = "Assistente vocale",
                    style = typography.sectionHeader,
                    fontWeight = FontWeight.Bold,
                    color = colors.inkPrimary,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text = statusText,
                    style = typography.itemMeta,
                    color = colors.inkSecondary,
                )
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                onClick = onToggleMute,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = if (uiState.isMuted) {
                        Icons.AutoMirrored.Filled.VolumeOff
                    } else {
                        Icons.AutoMirrored.Filled.VolumeUp
                    },
                    contentDescription = if (uiState.isMuted) "Riattiva voce" else "Muto",
                    tint = if (uiState.isMuted) colors.warningInk else colors.inkSecondary,
                )
            }

            IconButton(
                onClick = onCancel,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "Chiudi assistente",
                    tint = colors.inkSecondary,
                )
            }
        }
    }
}

@Composable
private fun PromptAndTranscriptCard(
    uiState: VoiceAssistantUiState,
    colors: TogoColorScheme,
    typography: TogoTypographyTokens,
    spacing: TogoSpacingTokens,
) {
    val isListening = uiState.recognitionState.isListening
    val transcriptToShow = uiState.partialTranscript.takeIf { it.isNotBlank() }
        ?: uiState.snapshot.lastHeardText?.takeIf { it.isNotBlank() }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = colors.surfaceCard,
        border = BorderStroke(1.dp, colors.borderHairline),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(spacing.space3),
            verticalArrangement = Arrangement.spacedBy(spacing.space2),
        ) {
            if (uiState.promptText.isNotBlank()) {
                Text(
                    text = uiState.promptText,
                    style = typography.itemName,
                    color = colors.inkPrimary,
                )
            }

            if (isListening) {
                val normalizedRms = ((uiState.rmsLevel + 2f) / 12f).coerceIn(0.08f, 1.0f)
                LinearProgressIndicator(
                    progress = { normalizedRms },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp),
                    color = colors.accentHighlight,
                    trackColor = colors.surfaceSubtle,
                )
            }

            if (!transcriptToShow.isNullOrBlank()) {
                Text(
                    text = "Hai detto: \"$transcriptToShow\"",
                    style = typography.itemMeta,
                    color = colors.inkSecondary,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DraftChipsSection(
    snapshot: VoiceDialogSnapshot,
    colors: TogoColorScheme,
    typography: TogoTypographyTokens,
    spacing: TogoSpacingTokens,
) {
    val product = snapshot.selectedProduct ?: return
    val chips = buildList {
        add("Prodotto" to product.name)
        if (snapshot.hasQuantityBeenAddressed && snapshot.quantity > 0.0) {
            add("Quantità" to quantityLabel(snapshot.quantity, snapshot.unit))
        }
        snapshot.brand?.takeIf { it.isNotBlank() }?.let { add("Marca" to it) }
        snapshot.variant?.takeIf { it.isNotBlank() }?.let { add("Variante" to it) }
        snapshot.condition?.takeIf { it.isNotBlank() }?.let { add("Tipo" to it) }
    }
    if (chips.isEmpty()) return

    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(spacing.space2),
        verticalArrangement = Arrangement.spacedBy(spacing.space2),
    ) {
        chips.forEach { (label, value) ->
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = colors.surfaceSubtle,
                border = BorderStroke(1.dp, colors.borderHairline),
            ) {
                Text(
                    text = "$label: $value",
                    style = typography.caption,
                    color = colors.inkPrimary,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StepContextualControls(
    snapshot: VoiceDialogSnapshot,
    colors: TogoColorScheme,
    typography: TogoTypographyTokens,
    spacing: TogoSpacingTokens,
    onCandidateSelected: (CanonicalProduct) -> Unit,
    onCategorySelected: (CategorySuggestion) -> Unit,
    onCategoryParked: (Boolean) -> Unit,
    onQuickReply: (String) -> Unit,
    onFinishOrConfirm: () -> Unit,
    onDuplicateOptionSelected: (ResolutionOption) -> Unit,
    onRetryListening: () -> Unit,
    onOpenManualInput: () -> Unit,
    onCancel: () -> Unit,
) {
    val pausedStep = snapshot.step as? VoiceDialogStep.RetryPaused
    val activeStep = pausedStep?.pausedStep ?: snapshot.step

    if (pausedStep != null) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(10.dp),
            color = colors.surfaceSubtle,
            border = BorderStroke(1.dp, colors.accentWarning),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(spacing.space3),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.space2),
            ) {
                Icon(
                    imageVector = Icons.Filled.Warning,
                    contentDescription = null,
                    tint = colors.warningInk,
                )
                Text(
                    text = pausedStep.reason,
                    style = typography.itemMeta,
                    color = colors.warningInk,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }

    when (activeStep) {
        is VoiceDialogStep.CategorizingNewProduct -> {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(spacing.space2),
            ) {
                Text(activeStep.productName, style = typography.itemName, color = colors.inkPrimary)
                activeStep.activeSuggestion?.let { suggestion ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        color = colors.surfaceSubtle,
                        border = BorderStroke(1.dp, colors.borderCrisp),
                    ) {
                        Column(Modifier.padding(spacing.space3)) {
                            Text(
                                "${suggestion.level1Name} › ${suggestion.level2Name} › ${suggestion.level3Name}",
                                style = typography.itemName,
                                color = colors.inkPrimary,
                            )
                            if (suggestion.exampleProducts.isNotEmpty()) {
                                Text(
                                    "Esempi: ${suggestion.exampleProducts.joinToString()}",
                                    style = typography.itemMeta,
                                    color = colors.inkPrimary,
                                )
                            }
                        }
                    }
                    Button(
                        onClick = { onCategorySelected(suggestion) },
                        modifier = Modifier.fillMaxWidth().height(48.dp)
                            .semantics { contentDescription = "Conferma categoria ${suggestion.level3Name}" },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.accentAction, contentColor = colors.inkInverse,
                        ),
                    ) { Text("Conferma categoria") }
                }
                activeStep.suggestions.filterIndexed { index, _ ->
                    index != activeStep.currentIndex && !activeStep.awaitingHint
                }.take(2).forEach { suggestion ->
                    OutlinedButton(
                        onClick = { onCategorySelected(suggestion) },
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                    ) {
                        Text("${suggestion.level1Name} › ${suggestion.level3Name}", color = colors.inkPrimary)
                    }
                }
                Text("Da classificare", style = typography.itemMeta, color = colors.inkPrimary)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(spacing.space2)) {
                    listOf(true to "Alimentare", false to "Non alimentare").forEach { (isFood, label) ->
                        OutlinedButton(onClick = { onCategoryParked(isFood) }, modifier = Modifier.height(48.dp)) {
                            Text(label, color = colors.inkPrimary)
                        }
                    }
                }

            }
        }
        is VoiceDialogStep.Disambiguating -> {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(spacing.space2),
            ) {
                activeStep.candidates.forEachIndexed { index, candidate ->
                    OutlinedButton(
                        onClick = { onCandidateSelected(candidate) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .semantics { contentDescription = "Opzione ${index + 1}: ${candidate.name}" },
                        border = BorderStroke(1.dp, colors.borderCrisp),
                    ) {
                        Text(
                            text = "${index + 1}. ${candidate.name}",
                            style = typography.itemName,
                            color = colors.inkPrimary,
                        )
                    }
                }
                OutlinedButton(
                    onClick = { onQuickReply("nuovo") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    border = BorderStroke(1.dp, colors.accentHighlight),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Add,
                        contentDescription = null,
                        tint = colors.accentHighlight,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Nuovo prodotto",
                        style = typography.itemMeta,
                        color = colors.accentHighlight,
                    )
                }
            }
        }

        is VoiceDialogStep.AskingCondition -> {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(spacing.space2),
                verticalArrangement = Arrangement.spacedBy(spacing.space2),
            ) {
                activeStep.options.forEach { option ->
                    OutlinedButton(
                        onClick = { onQuickReply(option) },
                        modifier = Modifier.height(48.dp),
                        border = BorderStroke(1.dp, colors.borderCrisp),
                    ) {
                        Text(
                            text = option,
                            style = typography.itemMeta,
                            color = colors.inkPrimary,
                        )
                    }
                }
            }
        }

        is VoiceDialogStep.ResolvingDuplicate -> {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(spacing.space2),
            ) {
                if (activeStep.canSum) {
                    Button(
                        onClick = { onDuplicateOptionSelected(ResolutionOption.SUM) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.accentAction,
                            contentColor = colors.inkInverse,
                        ),
                    ) {
                        Text("Somma quantità")
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(spacing.space2),
                ) {
                    OutlinedButton(
                        onClick = { onDuplicateOptionSelected(ResolutionOption.REPLACE) },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp),
                        border = BorderStroke(1.dp, colors.borderCrisp),
                    ) {
                        Text("Sostituisci", color = colors.inkPrimary)
                    }
                    OutlinedButton(
                        onClick = { onDuplicateOptionSelected(ResolutionOption.SEPARATE) },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp),
                        border = BorderStroke(1.dp, colors.borderCrisp),
                    ) {
                        Text("Aggiungi a parte", color = colors.inkPrimary)
                    }
                }
            }
        }

        VoiceDialogStep.ConfirmingSummary -> {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(spacing.space2),
            ) {
                OutlinedButton(
                    onClick = onCancel,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                    border = BorderStroke(1.dp, colors.borderCrisp),
                ) {
                    Text("No, annulla", color = colors.inkPrimary)
                }
                Button(
                    onClick = onFinishOrConfirm,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.accentSuccess,
                        contentColor = TogoColorTokens.OnAccent,
                    ),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Check,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Sì, aggiungi")
                }
            }
        }

        else -> Unit
    }

    if (pausedStep != null) {
        Button(
            onClick = onRetryListening,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = colors.accentAction,
                contentColor = colors.inkInverse,
            ),
        ) {
            Icon(
                imageVector = Icons.Filled.Refresh,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text("Riprova microfono")
        }
        if (pausedStep.isPermissionError) {
            val context = androidx.compose.ui.platform.LocalContext.current
            Spacer(modifier = Modifier.height(8.dp))
            androidx.compose.material3.OutlinedButton(
                onClick = {
                    runCatching {
                        context.startActivity(
                            android.content.Intent(
                                android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                android.net.Uri.fromParts("package", context.packageName, null),
                            ).apply {
                                addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                            },
                        )
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = colors.inkPrimary,
                ),
                border = androidx.compose.foundation.BorderStroke(1.dp, colors.borderHairline),
            ) {
                Text("Apri Impostazioni")
            }
        }
    }
}

@Composable
private fun EmergencyAndNavigationControls(
    uiState: VoiceAssistantUiState,
    colors: TogoColorScheme,
    typography: TogoTypographyTokens,
    spacing: TogoSpacingTokens,
    onSkipStep: () -> Unit,
    onFinishOrConfirm: () -> Unit,
    onRetryListening: () -> Unit,
    onOpenManualInput: () -> Unit,
    onCancel: () -> Unit,
) {
    val snapshot = uiState.snapshot
    val activeStep = if (snapshot.step is VoiceDialogStep.RetryPaused) {
        snapshot.step.pausedStep
    } else {
        snapshot.step
    }
    if (snapshot.step is VoiceDialogStep.CompletedSaved) return

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(spacing.space2),
    ) {
        if (snapshot.canSkipCurrentStep || (snapshot.selectedProduct != null && activeStep !is VoiceDialogStep.ResolvingDuplicate && activeStep != VoiceDialogStep.ConfirmingSummary)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(spacing.space2),
            ) {
                if (snapshot.canSkipCurrentStep) {
                    OutlinedButton(
                        onClick = onSkipStep,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp),
                        border = BorderStroke(1.dp, colors.borderCrisp),
                    ) {
                        Text("Salta", color = colors.inkPrimary)
                    }
                }
                if (snapshot.selectedProduct != null &&
                    activeStep !is VoiceDialogStep.ResolvingDuplicate &&
                    activeStep != VoiceDialogStep.ConfirmingSummary
                ) {
                    Button(
                        onClick = onFinishOrConfirm,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.accentAction,
                            contentColor = colors.inkInverse,
                        ),
                    ) {
                        Text("Fatto")
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(
                onClick = onOpenManualInput,
                modifier = Modifier.height(48.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Edit,
                    contentDescription = null,
                    tint = colors.accentHighlight,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Inserisci a mano",
                    style = typography.itemMeta,
                    color = colors.accentHighlight,
                )
            }

            if (snapshot.step !is VoiceDialogStep.RetryPaused && !uiState.recognitionState.isListening) {
                TextButton(
                    onClick = onRetryListening,
                    modifier = Modifier.height(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Mic,
                        contentDescription = null,
                        tint = colors.inkPrimary,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "Parla",
                        style = typography.itemMeta,
                        color = colors.inkPrimary,
                    )
                }
            }

            TextButton(
                onClick = onCancel,
                modifier = Modifier.height(48.dp),
            ) {
                Text(
                    text = "Annulla",
                    style = typography.itemMeta,
                    color = colors.inkSecondary,
                )
            }
        }
    }
}
