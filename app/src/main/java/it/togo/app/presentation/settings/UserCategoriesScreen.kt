package it.togo.app.presentation.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import it.togo.app.presentation.components.dialogAccessibilityModifier
import it.togo.app.ui.theme.togoColors
import it.togo.app.ui.theme.togoShapes
import it.togo.app.ui.theme.togoSpacing
import it.togo.app.ui.theme.togoTypography

/**
 * Sezione Impostazioni -> "Le mie categorie" (FR-12).
 *
 * Mostra solo le categorie di Livello 3 create dall'utente (`is_user_defined = 1`),
 * consentendo di rinominarle o eliminarle in sicurezza.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UserCategoriesScreen(
    viewModel: UserDataViewModel,
    onBack: () -> Unit,
) {
    val uiState by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val colors = togoColors()
    val typography = togoTypography()
    val spacing = togoSpacing()

    var editingItem by remember { mutableStateOf<UserCategoryItem?>(null) }
    var deletingItem by remember { mutableStateOf<UserCategoryItem?>(null) }
    var forceDeleteConfirm by remember { mutableStateOf<UserDataEvent.CategoryDeleteNeedsConfirm?>(null) }
    var dialogError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                UserDataEvent.CategoryUpdated -> {
                    editingItem = null
                    dialogError = null
                    snackbarHostState.showSnackbar("Categoria aggiornata")
                }

                UserDataEvent.CategoryDeleted -> {
                    deletingItem = null
                    forceDeleteConfirm = null
                    dialogError = null
                    snackbarHostState.showSnackbar("Categoria eliminata")
                }

                is UserDataEvent.CategoryDeleteNeedsConfirm -> {
                    deletingItem = null
                    forceDeleteConfirm = event
                }

                is UserDataEvent.Error -> {
                    if (editingItem != null) {
                        dialogError = event.message
                    } else {
                        snackbarHostState.showSnackbar(event.message)
                    }
                }

                else -> Unit
            }
        }
    }

    editingItem?.let { item ->
        RenameCategoryDialog(
            item = item,
            errorMessage = dialogError,
            onClearError = { dialogError = null },
            onDismiss = {
                editingItem = null
                dialogError = null
            },
            onConfirm = { newName ->
                dialogError = null
                viewModel.renameCategory(item.level3.id, newName)
            },
        )
    }

    deletingItem?.let { item ->
        AlertDialog(
            modifier = dialogAccessibilityModifier("Eliminare la categoria?"),
            onDismissRequest = { deletingItem = null },
            title = { Text("Eliminare la categoria?", style = typography.itemTitle) },
            text = {
                Text(
                    text = "Vuoi eliminare «${item.level3.name}» (${item.parentPath})?",
                    style = typography.itemMeta,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteCategory(
                            id = item.level3.id,
                            name = item.level3.name,
                            deleteProducts = false,
                        )
                    },
                ) {
                    Text("Elimina", color = colors.warningInk)
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingItem = null }) {
                    Text("Annulla")
                }
            },
        )
    }

    forceDeleteConfirm?.let { pending ->
        AlertDialog(
            modifier = dialogAccessibilityModifier("Categoria con prodotti"),
            onDismissRequest = { forceDeleteConfirm = null },
            title = { Text("Categoria non vuota", style = typography.itemTitle) },
            text = {
                val label = if (pending.productCount == 1) {
                    "1 prodotto collegato"
                } else {
                    "${pending.productCount} prodotti collegati"
                }
                Text(
                    text = "«${pending.name}» contiene $label. Eliminandola verranno rimossi " +
                        "anche questi prodotti dal catalogo (le voci già in lista o storico " +
                        "manterranno il proprio nome). Continuare?",
                    style = typography.itemMeta,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteCategory(
                            id = pending.id,
                            name = pending.name,
                            deleteProducts = true,
                        )
                    },
                ) {
                    Text("Elimina tutto", color = colors.warningInk)
                }
            },
            dismissButton = {
                TextButton(onClick = { forceDeleteConfirm = null }) {
                    Text("Annulla")
                }
            },
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Le mie categorie", style = typography.sectionHeader) },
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
        if (uiState.userCategories.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(spacing.space4),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "Non hai ancora creato categorie personalizzate.",
                    style = typography.itemMeta,
                    color = colors.inkSecondary,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentPadding = PaddingValues(spacing.space3),
                verticalArrangement = Arrangement.spacedBy(spacing.space2),
            ) {
                items(uiState.userCategories, key = { it.level3.id }) { item ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = togoShapes().md,
                        color = colors.surfaceSubtle,
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .padding(
                                    start = spacing.space3,
                                    end = spacing.space1,
                                    top = spacing.space2,
                                    bottom = spacing.space2,
                                ),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.level3.name,
                                    style = typography.itemTitle,
                                    color = colors.inkPrimary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = item.parentPath,
                                    style = typography.caption,
                                    color = colors.inkSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            IconButton(
                                onClick = {
                                    dialogError = null
                                    editingItem = item
                                },
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Edit,
                                    contentDescription = "Rinomina ${item.level3.name}",
                                    tint = colors.inkSecondary,
                                )
                            }
                            IconButton(
                                onClick = { deletingItem = item },
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Delete,
                                    contentDescription = "Elimina ${item.level3.name}",
                                    tint = colors.warningInk,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RenameCategoryDialog(
    item: UserCategoryItem,
    errorMessage: String?,
    onClearError: () -> Unit,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    val colors = togoColors()
    val typography = togoTypography()
    val spacing = togoSpacing()
    var name by remember(item.level3.id) { mutableStateOf(item.level3.name) }

    AlertDialog(
        modifier = dialogAccessibilityModifier("Rinomina categoria")
            .testTag("rename_category_dialog"),
        onDismissRequest = onDismiss,
        title = { Text("Rinomina categoria", style = typography.itemTitle) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(spacing.space2)) {
                Text(
                    text = item.parentPath,
                    style = typography.caption,
                    color = colors.inkSecondary,
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        name = it
                        if (errorMessage != null) onClearError()
                    },
                    label = { Text("Nome categoria") },
                    singleLine = true,
                    isError = errorMessage != null,
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colors.accentHighlight,
                        unfocusedBorderColor = colors.borderCrisp,
                        errorBorderColor = colors.warningInk,
                        focusedLabelColor = colors.accentHighlight,
                        unfocusedLabelColor = colors.inkSecondary,
                        focusedTextColor = colors.inkPrimary,
                        unfocusedTextColor = colors.inkPrimary,
                        cursorColor = colors.accentHighlight,
                    ),
                )
                if (errorMessage != null) {
                    Text(
                        text = errorMessage,
                        style = typography.caption,
                        color = colors.warningInk,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(name) }) {
                Text("Salva")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Annulla")
            }
        },
    )
}
