package it.togo.app.presentation.history

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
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
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import it.togo.app.core.TogoLog
import it.togo.app.domain.model.HistoricalItem
import it.togo.app.presentation.activelist.quantityLabel
import it.togo.app.ui.theme.togoColors
import it.togo.app.ui.theme.togoShapes
import it.togo.app.ui.theme.togoSpacing
import it.togo.app.ui.theme.togoTypography
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Schermata Storico prodotti acquistati.
 *
 * Funzionalità:
 * - Lista storico ordinata per data decrescente
 * - Ricerca per nome prodotto
 * - Riaggiunta alla lista attiva
 *
 * Design System: 100% token TogoTheme.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    viewModel: HistoryViewModel,
    onBack: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsState()
    val searchQuery by viewModel.searchQuery.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val colors = togoColors()
    val typography = togoTypography()
    val spacing = togoSpacing()
    val shapes = togoShapes()

    // TextFieldValue locale sincrono: preserva selezione cursore e composizione IME
    // anche durante filtraggi o aggiornamenti asincroni dello storico.
    var searchFieldValue by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(searchQuery, TextRange(searchQuery.length)))
    }
    LaunchedEffect(searchQuery) {
        if (searchFieldValue.text != searchQuery) {
            searchFieldValue = TextFieldValue(searchQuery, TextRange(searchQuery.length))
        }
    }

    // Mostra snackbar quando snackbarMessage è impostato (snackbarId distingue messaggi uguali consecutivi)
    LaunchedEffect(uiState.snackbarId, uiState.snackbarMessage) {
        uiState.snackbarMessage?.let { message ->
            snackbarHostState.showSnackbar(message)
            viewModel.clearSnackbar()
        }
    }

    LaunchedEffect(Unit) {
        TogoLog.d("HistoryScreen: aperta")
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Storico", style = typography.sectionHeader) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.Filled.ArrowBack,
                            contentDescription = "Indietro"
                        )
                    }
                },
                colors = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(
                    containerColor = colors.surface,
                    titleContentColor = colors.inkPrimary
                )
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(spacing.space4),
            verticalArrangement = Arrangement.spacedBy(spacing.space3)
        ) {
            // Campo ricerca: usa il bordo OutlinedTextField nativo con i token TOGO,
            // evitando il doppio bordo blu esterno sovrapposto all'etichetta.
            OutlinedTextField(
                value = searchFieldValue,
                onValueChange = { newValue ->
                    searchFieldValue = newValue
                    if (newValue.text != searchQuery) {
                        viewModel.onSearchQueryChange(newValue.text)
                    }
                },
                label = { Text("Cerca nello storico", style = typography.caption) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Filled.Search,
                        contentDescription = null
                    )
                },
                trailingIcon = if (searchFieldValue.text.isNotEmpty()) {
                    {
                        IconButton(
                            onClick = {
                                searchFieldValue = TextFieldValue("")
                                viewModel.onSearchQueryChange("")
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "Cancella ricerca"
                            )
                        }
                    }
                } else {
                    null
                },
                singleLine = true,
                textStyle = typography.itemName,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("history_search_field"),
                shape = shapes.md,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = colors.inkPrimary,
                    unfocusedTextColor = colors.inkPrimary,
                    cursorColor = colors.inkPrimary,
                    focusedBorderColor = colors.inkPrimary,
                    unfocusedBorderColor = colors.borderHairline,
                    focusedLabelColor = colors.inkPrimary,
                    unfocusedLabelColor = colors.inkSecondary,
                    focusedLeadingIconColor = colors.inkPrimary,
                    unfocusedLeadingIconColor = colors.inkSecondary,
                    focusedTrailingIconColor = colors.inkPrimary,
                    unfocusedTrailingIconColor = colors.inkSecondary,
                    focusedContainerColor = colors.surfaceCard,
                    unfocusedContainerColor = colors.surfaceCard,
                )
            )

            // Contenuto
            if (uiState.isEmpty) {
                EmptyState(
                    query = uiState.searchQuery,
                    colors = colors,
                    typography = typography,
                    spacing = spacing
                )
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(spacing.space2)
                ) {
                    items(uiState.filteredItems, key = { it.id }) { item ->
                        HistoryItemRow(
                            item = item,
                            productName = uiState.productNames[item.productId]
                                ?: item.productName
                                ?: "Prodotto #${item.productId}",
                            onReAdd = { viewModel.reAddToActiveList(item) },
                            colors = colors,
                            typography = typography,
                            spacing = spacing
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyState(
    query: String,
    colors: it.togo.app.ui.theme.TogoColors,
    typography: it.togo.app.ui.theme.TogoTypography,
    spacing: it.togo.app.ui.theme.TogoSpacing
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = if (query.isBlank()) "Nessun prodotto acquistato" else "Nessun risultato per '$query'",
            style = typography.itemMeta,
            color = colors.inkSecondary,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun HistoryItemRow(
    item: HistoricalItem,
    productName: String,
    onReAdd: () -> Unit,
    colors: it.togo.app.ui.theme.TogoColors,
    typography: it.togo.app.ui.theme.TogoTypography,
    spacing: it.togo.app.ui.theme.TogoSpacing
) {
    val dateFormat = remember { SimpleDateFormat("dd MMM yyyy", Locale.ITALIAN) }

    Surface(
        shape = RoundedCornerShape(8.dp),
        color = colors.surfaceVariant,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(spacing.space3),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                // Nome prodotto reale (da catalogo, con fallback a ID)
                Text(
                    text = productName,
                    style = typography.itemTitle,
                    color = colors.inkPrimary
                )
                // Marca, variante e conservazione sono opzionali: mostriamo solo
                // quelle valorizzate, separate da un punto mediano.
                val attributes = listOfNotNull(
                    item.brand?.takeIf { it.isNotBlank() },
                    item.variant?.takeIf { it.isNotBlank() },
                    item.condition?.takeIf { it.isNotBlank() },
                )
                if (attributes.isNotEmpty()) {
                    Text(
                        text = attributes.joinToString(" · "),
                        style = typography.itemMeta,
                        color = colors.inkSecondary
                    )
                }
                if (item.hasQuantity) {
                    Text(
                        text = quantityLabel(item.lastQuantity, item.lastUnit),
                        style = typography.itemMeta,
                        color = colors.inkSecondary
                    )
                }
                Text(
                    text = dateFormat.format(Date(item.purchasedAt)),
                    style = typography.caption,
                    color = colors.inkSecondary
                )
            }

            IconButton(
                onClick = onReAdd,
                modifier = Modifier.semantics {
                    contentDescription = "Aggiungi $productName alla lista"
                },
            ) {
                Text(
                    text = "+",
                    style = typography.sectionHeader,
                    color = colors.accent
                )
            }
        }
    }
}
