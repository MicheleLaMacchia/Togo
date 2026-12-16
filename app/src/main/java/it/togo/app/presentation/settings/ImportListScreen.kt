package it.togo.app.presentation.settings

import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import it.togo.app.domain.usecase.ImportPlan
import it.togo.app.ui.theme.togoColors
import it.togo.app.ui.theme.togoShapes
import it.togo.app.ui.theme.togoSpacing
import it.togo.app.ui.theme.togoTypography
import it.togo.app.presentation.components.dialogAccessibilityModifier

private const val FORMAT_EXAMPLE = """[FRUTTA E VERDURA]
+ FRUTTA FRESCA
- MELE
  Golden Delicious 2 pz

[DA FARE]
+ CASA
- URGENTE
  Comprare batterie"""

/**
 * Schermata "Importa lista".
 *
 * L'utente incolla il testo prodotto dall'export di TOGO. Il pulsante analizza
 * il testo: se il formato non è valido compare un messaggio inline accessibile
 * con il motivo, se è valido compare la conferma con il numero di prodotti e
 * azioni da importare.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportListScreen(
    viewModel: ImportListViewModel,
    onBack: () -> Unit,
) {
    val uiState by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val errorFocusRequester = remember { androidx.compose.ui.focus.FocusRequester() }
    val colors = togoColors()
    val typography = togoTypography()
    val spacing = togoSpacing()

    LaunchedEffect(uiState.successMessage) {
        val message = uiState.successMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.consumeSuccess()
    }

    LaunchedEffect(uiState.errorMessage) {
        if (uiState.errorMessage != null) {
            errorFocusRequester.requestFocus()
        }
    }

    uiState.confirmation?.let { plan ->
        ImportPreviewDialog(
            plan = plan,
            isImporting = uiState.isImporting,
            onConfirm = viewModel::confirmImport,
            onDismiss = viewModel::cancelImport,
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Importa lista", style = typography.sectionHeader) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.Filled.ArrowBack,
                            contentDescription = "Indietro",
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = colors.surface,
                    titleContentColor = colors.inkPrimary,
                ),
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(spacing.space4),
            verticalArrangement = Arrangement.spacedBy(spacing.space3),
        ) {
            Text(
                text = "Incolla il testo che hai esportato da TOGO. L'import legge " +
                    "prodotti, categorie, quantità e unità.",
                style = typography.itemMeta,
                color = colors.inkPrimary,
            )

            Text(
                text = "Formato atteso:",
                style = typography.caption,
                color = colors.inkSecondary,
            )

            Text(
                text = FORMAT_EXAMPLE,
                style = typography.itemMeta,
                color = colors.inkSecondary,
            )

            OutlinedTextField(
                value = uiState.text,
                onValueChange = viewModel::onTextChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 220.dp),
                label = { Text("Testo della lista") },
                placeholder = { Text("Incolla qui il testo esportato...") },
                minLines = 8,
                maxLines = 16,
                isError = uiState.errorMessage != null,
                enabled = !uiState.isAnalyzing && !uiState.isImporting,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = colors.accentHighlight,
                    unfocusedBorderColor = colors.borderCrisp,
                    errorBorderColor = colors.warningInk,
                    focusedLabelColor = colors.accentHighlight,
                    unfocusedLabelColor = colors.inkSecondary,
                    errorLabelColor = colors.warningInk,
                    focusedTextColor = colors.inkPrimary,
                    unfocusedTextColor = colors.inkPrimary,
                    cursorColor = colors.accentHighlight,
                ),
            )

            TextButton(
                onClick = viewModel::clearText,
                enabled = uiState.text.isNotEmpty() &&
                    !uiState.isAnalyzing &&
                    !uiState.isImporting,
                modifier = Modifier.align(Alignment.End),
            ) {
                Text("Svuota")
            }

            uiState.errorMessage?.let { message ->
                Surface(
                    color = colors.surfaceSubtle,
                    shape = togoShapes().md,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, colors.warningInk, togoShapes().md)
                        .focusRequester(errorFocusRequester)
                        .focusable()
                        .semantics(mergeDescendants = true) {
                            liveRegion = LiveRegionMode.Assertive
                        },
                ) {
                    Column(
                        modifier = Modifier.padding(spacing.space3),
                        verticalArrangement = Arrangement.spacedBy(spacing.space1),
                    ) {
                        Text(
                            text = "Impossibile importare",
                            style = typography.itemTitle,
                            color = colors.warningInk,
                        )
                        Text(
                            text = message,
                            style = typography.itemMeta,
                            color = colors.inkPrimary,
                        )
                    }
                }
            }

            if (uiState.isAnalyzing) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spacing.space2),
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = colors.accentAction,
                    )
                    Text(
                        text = "Analisi del testo...",
                        style = typography.itemMeta,
                        color = colors.inkSecondary,
                    )
                }
            }

            Button(
                onClick = viewModel::analyze,
                modifier = Modifier.fillMaxWidth(),
                enabled = uiState.text.isNotBlank() &&
                    !uiState.isAnalyzing &&
                    !uiState.isImporting,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.accentAction,
                    contentColor = colors.inkInverse,
                    disabledContainerColor = colors.surfaceSubtle,
                    disabledContentColor = colors.inkSecondary,
                ),
            ) {
                Text("Analizza e importa", style = typography.sectionHeader)
            }
        }
    }
}

@Composable
internal fun ImportPreviewDialog(
    plan: ImportPlan,
    isImporting: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = togoColors()
    val typography = togoTypography()
    val spacing = togoSpacing()

    AlertDialog(
        modifier = dialogAccessibilityModifier("Importa lista"),
        onDismissRequest = { if (!isImporting) onDismiss() },
        title = {
            Text(
                "Anteprima importazione",
                modifier = Modifier.semantics { heading() },
                style = typography.itemTitle,
            )
        },
        text = {
            Column(
                modifier = Modifier.semantics {
                    paneTitle = "Anteprima importazione"
                },
                verticalArrangement = Arrangement.spacedBy(spacing.space2),
            ) {
                Text(
                    text = "Prodotti da importare: ${plan.productCount}.",
                    style = typography.itemMeta,
                )
                Text(
                    text = "Azioni da importare: ${plan.actionCount}.",
                    style = typography.itemMeta,
                )
                Text(
                    text = "Azioni duplicate saltate: ${plan.skippedDuplicateActions}.",
                    style = typography.itemMeta,
                )
                Text(
                    text = "Categorie da creare: ${plan.newLevel3Count}.",
                    style = typography.caption,
                    color = colors.inkSecondary,
                )
                Text(
                    text = "Prodotti da creare: ${plan.newProductCount}.",
                    style = typography.caption,
                    color = colors.inkSecondary,
                )
                if (plan.productCount > 0) {
                    Text(
                        text = "I prodotti già presenti nella lista attiva verranno aggiornati.",
                        style = typography.caption,
                        color = colors.inkSecondary,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                enabled = !isImporting && (plan.productCount > 0 || plan.actionCount > 0),
            ) {
                if (isImporting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = colors.accentAction,
                    )
                } else {
                    val products = if (plan.productCount == 1) "prodotto" else "prodotti"
                    val actions = if (plan.actionCount == 1) "azione" else "azioni"
                    Text("Importa ${plan.productCount} $products e ${plan.actionCount} $actions")
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isImporting,
            ) {
                Text("Annulla")
            }
        },
    )
}
