package it.togo.app.presentation.additem

import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import it.togo.app.domain.category.CategorySuggestionEngine
import it.togo.app.domain.model.CanonicalProduct
import it.togo.app.domain.model.CatalogCategoryResult
import it.togo.app.domain.model.ShoppingItem
import it.togo.app.domain.model.StandardUnit
import it.togo.app.domain.parser.ParsedCommand
import it.togo.app.domain.repository.CatalogRepository
import it.togo.app.domain.repository.ShoppingListRepository
import it.togo.app.domain.repository.UserAttributeRepository
import it.togo.app.domain.usecase.AssignCanonicalCategoryUseCase
import it.togo.app.domain.usecase.CorrectCategoryUseCase
import it.togo.app.domain.usecase.CreateCanonicalProductUseCase
import it.togo.app.domain.usecase.CreateUserLevel3UseCase
import it.togo.app.ui.theme.componentTokens
import it.togo.app.ui.theme.togoColors
import it.togo.app.ui.theme.togoSpacing
import it.togo.app.ui.theme.togoTypography
import it.togo.app.presentation.components.dialogAccessibilityModifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.TextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.focus.FocusRequester
import org.koin.core.context.GlobalContext

/**
 * Modale a schermo intero "Aggiungi/Modifica Voce Manuale" - flusso multi-step.
 *
 * Non è una bottom sheet trascinabile: resta fissa a tutto schermo e si chiude
 * soltanto con la X. In questo modo lo scroll interno (in particolare la lista
 * dei risultati di ricerca) non sposta la modale.
 *
 * Step:
 * 1. Ricerca prodotto (autocomplete catalogo)
 * 2. Quantità + Unità compatibili
 * 3. Attributi opzionali (marca, variante, conservazione)
 * 4. Conferma
 *
 * Supporta due modalità:
 * - INSERT: nuova voce (parte da step 1)
 * - EDIT: modifica voce esistente (parte da step 2, pre-popolato)
 */
@Composable
fun AddItemBottomSheet(
    onDismiss: () -> Unit,
    editItem: ShoppingItem? = null,
    initialVoiceCommand: ParsedCommand? = null,
    initialOpenNewProductForm: Boolean = false,
    initialSuggestedLevel3Id: Long? = null,
) {
    // La factory esplicita permette di passare l'item in modifica; per
    // l'inserimento editItem è null e il ViewModel parte dallo step 1.
    // La chiave cambia a ogni apertura della sheet: evitando di riusare un
    // ViewModel con il vecchio editItem o il vecchio comando vocale, la
    // riapertura mostra i dati aggiornati.
    val viewModelKey = remember(
        editItem,
        initialVoiceCommand,
        initialOpenNewProductForm,
        initialSuggestedLevel3Id,
    ) {
        "add-item-${editItem?.id ?: "new"}-" +
            "${initialVoiceCommand?.hashCode() ?: "manual"}-" +
            "$initialOpenNewProductForm-$initialSuggestedLevel3Id-${System.nanoTime()}"
    }
    val viewModel: AddItemViewModel = viewModel(
        key = viewModelKey,
        factory = viewModelFactory {
            initializer {
                val koin = GlobalContext.get()
                AddItemViewModel(
                    catalogRepository = koin.get<CatalogRepository>(),
                    shoppingRepository = koin.get<ShoppingListRepository>(),
                    createProductUseCase = koin.get<CreateCanonicalProductUseCase>(),
                    createLevel3UseCase = koin.get<CreateUserLevel3UseCase>(),
                    correctCategoryUseCase = koin.get<CorrectCategoryUseCase>(),
                    userAttributeRepository = koin.get<UserAttributeRepository>(),
                    editItem = editItem,
                    initialVoiceCommand = initialVoiceCommand,
                    assignCategoryUseCase = koin.get<AssignCanonicalCategoryUseCase>(),
                    initialOpenNewProductForm = initialOpenNewProductForm,
                    categorySuggestionEngine = koin.getOrNull<CategorySuggestionEngine>(),
                    initialSuggestedLevel3Id = initialSuggestedLevel3Id,
                )
            }
        },
    )
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(viewModel) {
        viewModel.saved.collect { onDismiss() }
    }

    val colors = togoColors()
    val typography = togoTypography()
    val spacing = togoSpacing()
    val tokens = componentTokens()

    // Insets letti nella composizione dell'Activity, non in quella del Dialog.
    // Su Android 15 il Dialog può ricevere insets a zero pur estendendosi sotto
    // la barra di navigazione: in quel caso il pulsante "Avanti" resterebbe
    // coperto. Garantiamo perciò almeno 56.dp di spazio in basso, equivalenti
    // all'ingombro della barra a 3 pulsanti, sommandoli solo se l'inset reale
    // non li fornisce già.
    val safeDrawing = WindowInsets.safeDrawing.asPaddingValues()
    val safeDrawingBottom = safeDrawing.calculateBottomPadding()
    val minimumBottomInset = 56.dp
    val bottomFallback = if (safeDrawingBottom < minimumBottomInset) {
        minimumBottomInset - safeDrawingBottom
    } else {
        0.dp
    }

    // Modale a schermo intero, non trascinabile: si chiude solo con la X.
    // Un Dialog (invece di una ModalBottomSheet) impedisce sia lo swipe di
    // riduzione sia il conflitto tra lo scroll della lista risultati e il
    // trascinamento della sheet.
    Dialog(
        onDismissRequest = {
            // Intenzionalmente vuoto: la chiusura avviene solo con la X.
        },
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
            // Il Dialog occupa l'intera finestra: il contenuto viene poi
            // riportato dentro l'area sicura con gli insets letti
            // nell'Activity. Senza questo flag il decor può consumare gli
            // insets e il pulsante "Avanti" finisce sotto la barra di
            // navigazione a 3 pulsanti.
            decorFitsSystemWindows = false,
        ),
    ) {
            Column(
                modifier = Modifier
                    .then(dialogAccessibilityModifier("Inserimento prodotto"))
                    .fillMaxSize()
                    .background(colors.surfaceBase)
                    // Il Dialog è full-screen: applichiamo esplicitamente gli
                    // insets dell'Activity e un fallback per la barra a 3
                    // pulsanti, così "Avanti" resta sempre cliccabile.
                    .padding(safeDrawing)
                    .padding(bottom = bottomFallback)
                    .padding(top = spacing.space3),
                verticalArrangement = Arrangement.spacedBy(spacing.space2),
            ) {
                // Titolo step
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = spacing.space4, vertical = spacing.space2),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = when (uiState.currentStep) {
                            1 -> when {
                                viewModel.isEditMode -> "Modifica voce"
                                uiState.isNewProductFormVisible -> "Nuovo prodotto"
                                else -> "Cerca prodotto"
                            }
                            2 -> "Quantità e unità"
                            3 -> "Attributi (opzionali)"
                            4 -> "Conferma"
                            else -> if (viewModel.isEditMode) "Modifica voce" else "Aggiungi voce"
                        },
                        style = typography.titleScreen,
                        color = colors.inkPrimary,
                    )

                    // Chiudi
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Chiudi",
                            tint = colors.inkPrimary,
                        )
                    }
                }

                // Progress indicator step (nascosto nel form "Nuovo prodotto" della Story 7.1)
                if (!uiState.isNewProductFormVisible) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = spacing.space4, end = spacing.space4, bottom = spacing.space2),
                    horizontalArrangement = Arrangement.spacedBy(spacing.space2),
                ) {
                    val totalSteps = if (viewModel.isEditMode) 3 else 4
                    val startStep = if (viewModel.isEditMode) 2 else 1
                    
                    (startStep..4).forEach { step ->
                        Row(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(spacing.space1),
                        ) {
                            // Circle step
                            Box(
                                modifier = Modifier
                                    .size(24.dp)
                                    .background(
                                        color = if (uiState.currentStep == step) colors.accentHighlight else if (uiState.currentStep >= step) colors.inkPrimary else colors.borderHairline,
                                        shape = androidx.compose.foundation.shape.CircleShape,
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = (step - startStep + 1).toString(),
                                    style = typography.caption.copy(color = if (uiState.currentStep >= step) colors.inkInverse else colors.inkMuted),
                                )
                            }
                            // Linea progress (dopo il cerchio, tranne l'ultimo step)
                            if (step < 4) {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(2.dp)
                                        .background(if (uiState.currentStep > step) colors.accentHighlight else colors.borderHairline),
                                )
                            }
                        }
                    }
                }
                }

                // Contenuto step
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = spacing.space4, vertical = spacing.space2)
                        .weight(1f),
                    verticalArrangement = Arrangement.spacedBy(spacing.space3),
                ) {
                    when (uiState.currentStep) {
                        1 -> when {
                            viewModel.isEditMode -> Unit
                            uiState.isNewProductFormVisible -> NewProductForm(
                                name = uiState.newProductName,
                                taxonomy = uiState.taxonomy,
                                level1Id = uiState.newProductLevel1Id,
                                level2Id = uiState.newProductLevel2Id,
                                level3Id = uiState.newProductLevel3Id,
                                error = uiState.newProductError,
                                isSaving = uiState.isCreatingProduct,
                                isLevel3ProposalVisible = uiState.isLevel3ProposalVisible,
                                newLevel3Name = uiState.newLevel3Name,
                                level3ProposalError = uiState.level3ProposalError,
                                isCreatingLevel3 = uiState.isCreatingLevel3,
                                onNameChange = { viewModel.onEvent(AddItemUiEvent.NewProductNameChanged(it)) },
                                onLevel1Select = { viewModel.onEvent(AddItemUiEvent.NewProductLevel1Selected(it.id)) },
                                onLevel2Select = { viewModel.onEvent(AddItemUiEvent.NewProductLevel2Selected(it.id)) },
                                onLevel3Select = { viewModel.onEvent(AddItemUiEvent.NewProductLevel3Selected(it.id)) },
                                onShowLevel3Proposal = { viewModel.onEvent(AddItemUiEvent.ShowLevel3Proposal) },
                                onHideLevel3Proposal = { viewModel.onEvent(AddItemUiEvent.HideLevel3Proposal) },
                                onNewLevel3NameChange = { viewModel.onEvent(AddItemUiEvent.NewLevel3NameChanged(it)) },
                                onCreateLevel3 = { viewModel.onEvent(AddItemUiEvent.CreateNewLevel3) },
                                onCancel = { viewModel.onEvent(AddItemUiEvent.HideNewProductForm) },
                                onCreate = { viewModel.onEvent(AddItemUiEvent.CreateNewProduct) },
                                categorySuggestions = uiState.categorySuggestions,
                                topSuggestionConfidence = uiState.topSuggestionConfidence,
                                suggestedCategoryExamples = uiState.suggestedCategoryExamples,
                                selectedCategorySourceLabel = uiState.selectedCategorySourceLabel,
                                hasUserChosenCategory = uiState.hasUserChosenNewProductCategory,
                                isCategoryEditorExpanded = uiState.isNewProductCategoryExpanded,
                                similarProductQuery = uiState.similarProductQuery,
                                similarProductResults = uiState.similarProductResults,
                                isSearchingSimilarProducts = uiState.isSearchingSimilarProducts,
                                unclassifiedFoodSuggestion = uiState.unclassifiedFoodSuggestion,
                                unclassifiedNonFoodSuggestion = uiState.unclassifiedNonFoodSuggestion,
                                onAlternativeChipSelect = {
                                    viewModel.onEvent(AddItemUiEvent.NewProductAlternativeChipSelected(it))
                                },
                                onToggleCategoryEditor = {
                                    viewModel.onEvent(AddItemUiEvent.ToggleNewProductCategoryEditor)
                                },
                                onSimilarProductQueryChange = {
                                    viewModel.onEvent(AddItemUiEvent.SimilarProductQueryChanged(it))
                                },
                                onSimilarProductSelect = {
                                    viewModel.onEvent(AddItemUiEvent.SimilarProductSelected(it))
                                },
                                onClearSimilarProductSearch = {
                                    viewModel.onEvent(AddItemUiEvent.ClearSimilarProductSearch)
                                },
                                onParkUnclassifiedSelect = { isFood ->
                                    viewModel.onEvent(AddItemUiEvent.NewProductParkUnclassifiedSelected(isFood))
                                },
                            )
                            else -> SearchStep(
                                query = uiState.searchQuery,
                                onQueryChange = { viewModel.onEvent(AddItemUiEvent.SearchQueryChanged(it)) },
                                results = uiState.searchResults,
                                categoryResults = uiState.categoryResults,
                                activeCategory = uiState.activeCategory,
                                isSearching = uiState.isLoading,
                                errorMessage = uiState.errors["search"],
                                onProductClick = { viewModel.onEvent(AddItemUiEvent.ProductSelected(it)) },
                                onCategoryClick = { viewModel.onEvent(AddItemUiEvent.CategorySelected(it)) },
                                onClearCategoryFilter = { viewModel.onEvent(AddItemUiEvent.ClearCategoryFilter) },
                                onAddNewProduct = { viewModel.onEvent(AddItemUiEvent.ShowNewProductForm) },
                            )
                        }
                        2 -> Column {
                            if (viewModel.isEditMode && uiState.selectedProduct?.isUserDefined == true) {
                                Text(uiState.selectedCategoryPath, style = togoTypography().itemMeta, color = togoColors().inkPrimary)
                                TextButton(onClick = { viewModel.onEvent(AddItemUiEvent.ShowCategoryCorrection) }) {
                                    Text("Cambia categoria", color = togoColors().accentHighlight)
                                }
                            }
                            QuantityUnitStep(
                            quantityText = uiState.quantityText,
                            onQuantityChange = { viewModel.onEvent(AddItemUiEvent.QuantityChanged(it)) },
                            selectedUnit = uiState.selectedUnit,
                            onUnitChange = { viewModel.onEvent(AddItemUiEvent.UnitChanged(it)) },
                            compatibleUnits = uiState.compatibleUnits,
                            errorQuantity = uiState.errors["quantity"],
                            errorUnit = uiState.errors["unit"],
                            onClearQuantityAndUnit = {
                                viewModel.onEvent(AddItemUiEvent.ClearQuantityAndUnit)
                            },
                            )
                        }
                        3 -> uiState.selectedProduct?.let { product ->
                            AttributeStep(
                                product = product,
                                brand = uiState.brand,
                                onBrandChange = { viewModel.onEvent(AddItemUiEvent.BrandChanged(it)) },
                                brandSuggestions = uiState.brandSuggestions,
                                variant = uiState.variant,
                                onVariantChange = { viewModel.onEvent(AddItemUiEvent.VariantChanged(it)) },
                                variantSuggestions = uiState.variantSuggestions,
                                condition = uiState.condition,
                                onConditionChange = { viewModel.onEvent(AddItemUiEvent.ConditionChanged(it)) },
                            )
                        }
                        4 -> {
                            val product = uiState.selectedProduct ?: return@Column
                            val hasQuantity = uiState.hasQuantity
                            val unit = if (hasQuantity) {
                                uiState.selectedUnit
                                    ?: uiState.compatibleUnits.firstOrNull()
                            } else {
                                null
                            }
                            ConfirmStep(
                                product = product,
                                quantity = uiState.quantity.takeIf { hasQuantity },
                                unit = unit,
                                brand = uiState.brand,
                                variant = uiState.variant,
                                condition = uiState.condition,
                                categoryPath = uiState.selectedCategoryPath,
                                categoryMessage = uiState.categoryCorrectionMessage,
                                errorQuantity = uiState.errors["quantity"] ?: uiState.errors["confirm"],
                                onCorrectCategory = {
                                    viewModel.onEvent(AddItemUiEvent.ShowCategoryCorrection)
                                },
                                onConfirm = {
                                    viewModel.onEvent(AddItemUiEvent.Confirm)
                                },
                                onBack = { viewModel.onEvent(AddItemUiEvent.PreviousStep) },
                                colors = togoColors(),
                                typography = togoTypography(),
                                spacing = togoSpacing(),
                            )
                        }
                    }
                }

                // Bottoni navigazione (nascosti nel form "Nuovo prodotto": le azioni sono nel form)
                if (!uiState.isNewProductFormVisible) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = spacing.space4, top = spacing.space3, end = spacing.space4),
                    horizontalArrangement = Arrangement.spacedBy(spacing.space2),
                ) {
                    val minStep = if (viewModel.isEditMode) 2 else 1
                    if (uiState.currentStep > minStep) {
                        Button(
                            onClick = { viewModel.onEvent(AddItemUiEvent.PreviousStep) },
                            modifier = Modifier.weight(1f),
                            colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                                containerColor = colors.surfaceSubtle,
                                contentColor = colors.inkPrimary,
                            ),
                        ) {
                            Text("Indietro", style = typography.sectionHeader, color = colors.inkPrimary)
                        }
                    }

                    if (uiState.currentStep < 4) {
                        val canProceed = when (uiState.currentStep) {
                            1 -> uiState.canProceedToStep2
                            // Quantità e unità sono opzionali: "Avanti" non è
                            // più bloccato dalla loro assenza. Una quantità
                            // compilata ma non valida viene segnalata dal
                            // ViewModel al tap.
                            2 -> uiState.canProceedToStep3
                            else -> true
                        }
                        Button(
                            onClick = { viewModel.onEvent(AddItemUiEvent.NextStep) },
                            modifier = Modifier.weight(1f),
                            enabled = canProceed,
                            colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                                containerColor = colors.accentAction,
                                contentColor = colors.inkInverse,
                                // Disabilitato leggibile: borderHairline/inkMuted sono lo stesso
                                // #64748B in dark e renderebbero il testo invisibile.
                                disabledContainerColor = colors.surfaceSubtle,
                                disabledContentColor = colors.inkSecondary,
                            ),
                        ) {
                            Text("Avanti", style = typography.sectionHeader)
                        }
                    } else {
                        // Step 4 - Conferma
                        Button(
                            onClick = { viewModel.onEvent(AddItemUiEvent.Confirm) },
                            modifier = Modifier.weight(1f),
                            // La validazione finale (quantità inclusa) avviene
                            // in handleConfirm. Quantità e unità possono essere
                            // vuote: è sufficiente il prodotto.
                            enabled = uiState.isValidForConfirm && !uiState.isSaving,
                            colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                                containerColor = colors.accentSuccess,
                                // Il verde è condiviso tra i temi: il testo resta bianco fisso.
                                contentColor = tokens.bottomSheet.checkoutButtonContent,
                                disabledContainerColor = colors.surfaceSubtle,
                                disabledContentColor = colors.inkSecondary,
                            ),
                        ) {
                            Text(
                                text = when {
                                    uiState.isSaving -> "Salvataggio..."
                                    viewModel.isEditMode -> "Salva"
                                    else -> "Aggiungi"
                                },
                                style = typography.sectionHeader,
                            )
                        }
                    }
                }
                }

                androidx.compose.foundation.layout.Spacer(modifier = Modifier.padding(bottom = spacing.space4))
            }
    }

    // Story 7.1: avviso duplicato applicativo (nessun vincolo UNIQUE nel DB).
    uiState.duplicateCandidate?.let { candidate ->
        DuplicateProductWarningDialog(
            candidateName = candidate.name,
            newProductName = uiState.newProductName,
            onConfirm = { viewModel.onEvent(AddItemUiEvent.ConfirmDuplicateProduct) },
            onDismiss = { viewModel.onEvent(AddItemUiEvent.DismissDuplicateWarning) },
        )
    }

    // Story 7.2: avviso duplicato per il nuovo Livello 3. Il ViewModel azzera
    // l'altro candidato, quindi i due dialog non sono mai visibili insieme.
    uiState.duplicateLevel3Candidate?.let { candidate ->
        DuplicateLevel3WarningDialog(
            candidateName = candidate.name,
            newLevel3Name = uiState.newLevel3Name,
            onConfirm = { viewModel.onEvent(AddItemUiEvent.ConfirmDuplicateLevel3) },
            onDismiss = { viewModel.onEvent(AddItemUiEvent.DismissDuplicateLevel3Warning) },
        )
    }

    // FR-7 / AD-5: risoluzione duplicato per voce già in lista attiva o in "Presi".
    uiState.duplicatePrompt?.let { prompt ->
        DuplicateResolutionDialog(
            productName = prompt.draft.product.name,
            currentQuantity = prompt.existingItem.quantity,
            newQuantity = prompt.draft.quantity,
            canSum = prompt.canSum,
            onSelect = { viewModel.onEvent(AddItemUiEvent.ResolveDuplicate(it)) },
            currentUnit = prompt.existingItem.unit,
            newUnit = prompt.draft.unit,
            isInCheckedSection = prompt.existingItem.isChecked,
        )
    }

    // Story 3.6: correzione categoria + possibilità di ricordare la scelta.
    if (uiState.isCategoryCorrectionVisible && viewModel.isEditMode && uiState.selectedProduct?.isUserDefined == true) {
        UserProductCategoryDialog(
            state = uiState,
            onEvent = viewModel::onEvent,
        )
    } else if (uiState.isCategoryCorrectionVisible) {
        CategoryCorrectionDialog(
            taxonomy = uiState.taxonomy,
            level1Id = uiState.categoryCorrectionLevel1Id,
            level2Id = uiState.categoryCorrectionLevel2Id,
            level3Id = uiState.categoryCorrectionLevel3Id,
            expression = uiState.categoryCorrectionExpression,
            error = uiState.categoryCorrectionError,
            isSaving = uiState.isSavingCategoryRule,
            onLevel1Select = {
                viewModel.onEvent(AddItemUiEvent.CategoryCorrectionLevel1Selected(it))
            },
            onLevel2Select = {
                viewModel.onEvent(AddItemUiEvent.CategoryCorrectionLevel2Selected(it))
            },
            onLevel3Select = {
                viewModel.onEvent(AddItemUiEvent.CategoryCorrectionLevel3Selected(it))
            },
            onExpressionChange = {
                viewModel.onEvent(AddItemUiEvent.CategoryCorrectionExpressionChanged(it))
            },
            onConfirm = { viewModel.onEvent(AddItemUiEvent.ApplyCategoryCorrection) },
            onDismiss = { viewModel.onEvent(AddItemUiEvent.HideCategoryCorrection) },
        )
    }

    if (uiState.pendingCategoryCorrection != null) {
        RememberCategoryDialog(
            expression = uiState.pendingCategoryAssignment
                ?.userExpression
                .orEmpty(),
            isSaving = uiState.isSavingCategoryRule,
            onConfirm = { viewModel.onEvent(AddItemUiEvent.ConfirmRememberCategory) },
            onDismiss = { viewModel.onEvent(AddItemUiEvent.DismissRememberCategory) },
        )
    }
}

/** Step 1: Ricerca prodotto */
@Composable
fun SearchStep(
    query: String,
    onQueryChange: (String) -> Unit,
    results: List<CanonicalProduct>,
    categoryResults: List<CatalogCategoryResult>,
    activeCategory: CatalogCategoryResult?,
    isSearching: Boolean,
    onProductClick: (CanonicalProduct) -> Unit,
    onCategoryClick: (CatalogCategoryResult) -> Unit,
    onClearCategoryFilter: () -> Unit,
    onAddNewProduct: () -> Unit,
    errorMessage: String? = null,
) {
    val colors = togoColors()
    val typography = togoTypography()
    val spacing = togoSpacing()

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(spacing.space2),
    ) {
        ProductSearchField(
            query = query,
            onQueryChange = onQueryChange,
            results = results,
            categoryResults = categoryResults,
            activeCategory = activeCategory,
            isSearching = isSearching,
            onProductClick = onProductClick,
            onCategoryClick = onCategoryClick,
            onClearCategoryFilter = onClearCategoryFilter,
        )

        if (!errorMessage.isNullOrBlank()) {
            Text(
                text = errorMessage,
                style = typography.caption,
                color = colors.warningInk,
                modifier = Modifier.padding(horizontal = spacing.space2),
            )
        }

        // Story 7.1: accesso alla creazione manuale dopo una ricerca senza match.
        if (query.trim().length >= 2) {
            TextButton(
                onClick = onAddNewProduct,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = spacing.touchTargetMin),
                colors = ButtonDefaults.textButtonColors(contentColor = colors.accentAction),
            ) {
                Text(
                    text = "Non trovi il prodotto? Aggiungilo al catalogo",
                    style = typography.itemMeta,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** Step 2: Quantità + Unità */
@Composable
fun QuantityUnitStep(
    quantityText: String,
    onQuantityChange: (String) -> Unit,
    selectedUnit: StandardUnit?,
    onUnitChange: (StandardUnit) -> Unit,
    compatibleUnits: List<StandardUnit>,
    errorQuantity: String?,
    errorUnit: String?,
    onClearQuantityAndUnit: () -> Unit,
) {
    QuantityUnitPicker(
        quantityText = quantityText,
        onQuantityChange = onQuantityChange,
        selectedUnit = selectedUnit,
        onUnitChange = onUnitChange,
        compatibleUnits = compatibleUnits,
        errorQuantity = errorQuantity,
        errorUnit = errorUnit,
        onClearQuantityAndUnit = onClearQuantityAndUnit,
    )
}

/** Step 3: Attributi */
@Composable
fun AttributeStep(
    product: CanonicalProduct,
    brand: String,
    onBrandChange: (String) -> Unit,
    brandSuggestions: List<String>,
    variant: String,
    onVariantChange: (String) -> Unit,
    variantSuggestions: List<String>,
    condition: String,
    onConditionChange: (String) -> Unit,
) {
    AttributeSection(
        product = product,
        brand = brand,
        onBrandChange = onBrandChange,
        brandSuggestions = brandSuggestions,
        variant = variant,
        onVariantChange = onVariantChange,
        variantSuggestions = variantSuggestions,
        condition = condition,
        onConditionChange = onConditionChange,
    )
}

/** Step 4: Conferma */
@Composable
fun ConfirmStep(
    product: CanonicalProduct,
    quantity: Double?,
    unit: StandardUnit?,
    brand: String,
    variant: String,
    condition: String,
    errorQuantity: String?,
    onConfirm: () -> Unit,
    onBack: () -> Unit,
    colors: it.togo.app.ui.theme.TogoColorScheme,
    typography: it.togo.app.ui.theme.TogoTypography,
    spacing: it.togo.app.ui.theme.TogoSpacing,
    categoryPath: String = "",
    categoryMessage: String? = null,
    onCorrectCategory: () -> Unit = {},
) {
    val colorsLocal = colors
    val typographyLocal = typography
    val spacingLocal = spacing

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(spacingLocal.space3),
    ) {
        Text("Riepilogo", style = typographyLocal.sectionHeader, color = colorsLocal.inkPrimary)

        // Riepilogo prodotto
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SummaryRow("Prodotto", product.name, colorsLocal, typographyLocal)
            if (quantity != null && unit != null) {
                SummaryRow(
                    "Quantità",
                    "${formatQuantityText(quantity)} ${unit.displayName}",
                    colorsLocal,
                    typographyLocal,
                )
            } else {
                SummaryRow("Quantità", "Non specificata", colorsLocal, typographyLocal)
            }
            if (brand.isNotBlank()) SummaryRow("Marca", brand, colorsLocal, typographyLocal)
            if (variant.isNotBlank()) SummaryRow("Variante", variant, colorsLocal, typographyLocal)
            if (condition.isNotBlank()) SummaryRow("Conservazione", condition, colorsLocal, typographyLocal)
            SummaryRow(
                "Categoria",
                categoryPath.ifBlank { "Categoria non assegnata" },
                colorsLocal,
                typographyLocal,
            )
        }

        TextButton(
            onClick = onCorrectCategory,
            modifier = Modifier.padding(horizontal = 8.dp),
        ) {
            Text("Correggi categoria", style = typographyLocal.itemMeta)
        }

        if (categoryMessage != null) {
            val messageColor = when {
                categoryMessage == "Regola appresa salvata" -> colorsLocal.successInk
                categoryMessage == "Nessuna regola salvata" -> colorsLocal.inkSecondary
                else -> colorsLocal.warningInk
            }
            Text(
                text = categoryMessage,
                style = typographyLocal.caption,
                color = messageColor,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }

        if (errorQuantity != null) {
            Text(
                text = errorQuantity,
                style = typographyLocal.caption,
                color = colorsLocal.warningInk,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
    }
}

@Composable
private fun SummaryRow(label: String, value: String, colors: it.togo.app.ui.theme.TogoColorScheme, typography: it.togo.app.ui.theme.TogoTypography) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = typography.itemMeta, color = colors.inkSecondary)
        Text(value, style = typography.itemMeta.copy(color = colors.inkPrimary))
    }
}
