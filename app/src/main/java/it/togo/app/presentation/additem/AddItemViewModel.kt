package it.togo.app.presentation.additem

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import it.togo.app.domain.catalog.ProductNameNormalizer
import it.togo.app.domain.category.AssignmentSource
import it.togo.app.domain.category.CategoryAssignment
import it.togo.app.domain.category.CategorySuggestionEngine
import it.togo.app.domain.category.SemanticCategoryLexicon
import it.togo.app.domain.model.CanonicalProduct
import it.togo.app.domain.model.CatalogCategoryResult
import it.togo.app.domain.model.CategorySuggestion
import it.togo.app.domain.model.CategorySuggestionResult
import it.togo.app.domain.model.ResolutionOption
import it.togo.app.domain.model.ShoppingItem
import it.togo.app.domain.model.StandardUnit
import it.togo.app.domain.model.SuggestionConfidence
import it.togo.app.domain.model.SuggestionReason
import it.togo.app.domain.model.TaxonomyLevel
import it.togo.app.domain.model.UserAttributeType
import it.togo.app.domain.parser.ParsedCommand
import it.togo.app.domain.product.ProductUnitResolver
import it.togo.app.domain.repository.CatalogRepository
import it.togo.app.domain.repository.ShoppingListRepository
import it.togo.app.domain.repository.UserAttributeRepository
import it.togo.app.domain.usecase.AssignCanonicalCategoryUseCase
import it.togo.app.domain.usecase.CorrectCategoryUseCase
import it.togo.app.domain.usecase.CreateCanonicalProductUseCase
import it.togo.app.domain.usecase.CreateLevel3Result
import it.togo.app.domain.usecase.CreateProductResult
import it.togo.app.domain.usecase.CreateUserLevel3UseCase
import it.togo.app.domain.usecase.DuplicateOutcomeAction
import it.togo.app.domain.usecase.ResolveShoppingItemDuplicateUseCase
import it.togo.app.domain.usecase.ResolveVoiceProductUseCase
import it.togo.app.domain.usecase.VoiceItemDraft
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.UUID

/**
 * ViewModel per il Bottom Sheet "Aggiungi/Modifica Voce Manuale".
 *
 * Supporta due modalità:
 * - INSERT: nuova voce (default)
 * - EDIT: modifica voce esistente (pre-popolato, step 2 default)
 *
 * Gestisce:
 * - Ricerca prodotti con debounce 300ms
 * - Validazione step-by-step
 * - Mapping a ShoppingItem su conferma (insert o update)
 */
class AddItemViewModel(
    private val catalogRepository: CatalogRepository,
    private val shoppingRepository: ShoppingListRepository,
    private val createProductUseCase: CreateCanonicalProductUseCase,
    private val createLevel3UseCase: CreateUserLevel3UseCase,
    private val editItem: ShoppingItem? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val correctCategoryUseCase: CorrectCategoryUseCase? = null,
    private val userAttributeRepository: UserAttributeRepository? = null,
    private val initialVoiceCommand: ParsedCommand? = null,
    private val assignCategoryUseCase: AssignCanonicalCategoryUseCase? = null,
    private val initialOpenNewProductForm: Boolean = false,
    private val resolveDuplicateUseCase: ResolveShoppingItemDuplicateUseCase =
        ResolveShoppingItemDuplicateUseCase(
            shoppingListRepository = shoppingRepository,
            userAttributeRepository = userAttributeRepository,
            assignCanonicalCategoryUseCase = assignCategoryUseCase,
        ),
    private val categorySuggestionEngine: CategorySuggestionEngine? = null,
    private val initialSuggestedLevel3Id: Long? = null,
) : ViewModel() {

    // Flag per modalità edit - ora parte dello UI state
    val isEditMode: Boolean = editItem != null

    /**
     * Valori del comando vocale da applicare quando viene selezionato il
     * prodotto (match univoco o scelta dell'utente nella ricerca).
     */
    private var pendingVoicePrefill: VoicePrefill? = null
    private var selectionExpression: String? = null
    private var newProductSuggestionJob: Job? = null
    private var newProductInitializationJob: Job? = null
    private var editCategoryJob: Job? = null
    private var editCategorySearchJob: Job? = null
    private var similarProductSearchJob: Job? = null
    private var level3ExamplesJob: Job? = null
    private var hasUserToggledCategoryEditor: Boolean = false

    private val resolveVoiceProduct = ResolveVoiceProductUseCase(catalogRepository)

    // ---- State ----
    private val _uiState = MutableStateFlow(AddItemUiState(isEditMode = editItem != null))

    /** Emesso dopo un insert/update riuscito; la sheet si chiude. */
    private val _saved = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val saved: SharedFlow<Unit> = _saved.asSharedFlow()
    val uiState = _uiState.asStateFlow()

    // ---- Ricerca prodotti con debounce 300ms ----
    private val _searchQuery = MutableStateFlow("")
    val searchResults = _searchQuery
        .debounce(300) // debounce 300ms
        .distinctUntilChanged()
        .flatMapLatest { query ->
            if (query.length >= 2) {
                // Prodotti e categorie viaggiano insieme: i primi restano in
                // testa, le categorie vengono mostrate dopo un divisorio.
                combine(
                    catalogRepository.search(query),
                    searchCategoriesSafely(query),
                ) { products, categories -> products to categories }
                    .onStart { _uiState.update { it.copy(isLoading = true) } }
                    .onCompletion { _uiState.update { it.copy(isLoading = false) } }
                    .catch { error ->
                        _uiState.update { it.copy(isLoading = false, errors = it.errors + ("search" to (error.message ?: "Errore ricerca"))) }
                        emit(emptyList<CanonicalProduct>() to emptyList<CatalogCategoryResult>())
                    }
                    .onEach { (products, categories) ->
                        _uiState.update { state ->
                            // Con un filtro categoria attivo la lista mostra i
                            // prodotti della categoria, non i risultati testuali.
                            if (state.activeCategory != null) {
                                state.copy(isLoading = false)
                            } else {
                                state.copy(
                                    searchResults = sortProductsByRelevance(products, state.searchQuery),
                                    categoryResults = categories,
                                    isLoading = false,
                                )
                            }
                        }
                    }
            } else {
                kotlinx.coroutines.flow.flowOf(
                    emptyList<CanonicalProduct>() to emptyList<CatalogCategoryResult>()
                )
                    .onEach {
                        _uiState.update { state ->
                            if (state.activeCategory != null) {
                                state.copy(isLoading = false)
                            } else {
                                state.copy(
                                    searchResults = emptyList(),
                                    categoryResults = emptyList(),
                                    isLoading = false,
                                )
                            }
                        }
                    }
            }
        }
        .stateIn(
            viewModelScope,
            kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(),
            emptyList<CanonicalProduct>() to emptyList<CatalogCategoryResult>(),
        )

    init {
        searchResults.launchIn(viewModelScope)
        _searchQuery.value = ""
        loadTaxonomy()
        observeAttributeSuggestions()
        if (isEditMode) {
            initializeEditMode()
        } else if (initialOpenNewProductForm) {
            initializeVoiceNewProductHandoff(initialVoiceCommand)
        } else if (initialVoiceCommand != null) {
            initializeVoicePrefill(initialVoiceCommand)
        } else {
            _searchQuery.value = ""
        }
    }

    /**
     * Osserva le marche/varianti aggiunte dall'utente. In produzione il
     * registro `USER_ATTRIBUTE` è la fonte dei suggerimenti, così eliminare un
     * valore dalle Impostazioni lo rimuove davvero anche dai suggerimenti.
     * Senza registro (test/fake) si ricade sul comportamento storico basato su
     * lista attiva + storico.
     */
    private fun observeAttributeSuggestions() {
        viewModelScope.launch {
            try {
                val suggestions = userAttributeRepository?.observeSuggestions()
                    ?: shoppingRepository.getAttributeSuggestions()
                suggestions.collect { values ->
                    _uiState.update {
                        it.copy(
                            brandSuggestions = values.brands,
                            variantSuggestions = values.variants,
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Suggerimenti best-effort: il form resta usabile senza.
            }
        }
    }

    /**
     * Precompila marca/variante/conservazione con l'ultimo uso dello stesso
     * prodotto, così riaggiungendo una voce già conosciuta la si ritrova.
     *
     * Una variante già contenuta nel nome del prodotto (es. "Integrale" per
     * "Pane Integrale") non viene riproposta: sarebbe una duplicazione. Se il
     * comando vocale ha già espresso una variante, non se ne propone una
     * storica diversa: sarebbe in contraddizione con la richiesta dell'utente.
     */
    private fun prefillLastAttributes(
        product: CanonicalProduct,
        allowVariantHistory: Boolean = true,
    ) {
        viewModelScope.launch {
            try {
                val attributes = shoppingRepository.getLastAttributes(product.id)
                    ?: return@launch
                val lastVariant = attributes.variant.orEmpty()
                    .takeIf { it.isNotBlank() }
                    ?.takeIf { allowVariantHistory }
                    ?.takeIf { !productNameContains(product.name, it) }
                    .orEmpty()
                _uiState.update { state ->
                    if (state.selectedProduct?.id != product.id) return@update state
                    state.copy(
                        brand = state.brand.ifBlank { attributes.brand.orEmpty() },
                        variant = state.variant.ifBlank { lastVariant },
                        condition = state.condition.ifBlank { attributes.condition.orEmpty() },
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Precompilazione best-effort.
            }
        }
    }

    /** Carica la tassonomia per il form prodotto e per la correzione categoria. */
    private fun loadTaxonomy() {
        viewModelScope.launch {
            try {
                val levels = catalogRepository.getTaxonomy().first()
                _uiState.update { it.copy(taxonomy = levels) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // La UI mostra un errore solo quando serve davvero (creazione o correzione).
            }
        }
    }

    /** Inizializza stato per modalità edit */
    private fun initializeEditMode() {
        editItem?.let { item ->
            // Trova prodotto canonico per l'item
            viewModelScope.launch {
                try {
                    val catalogProduct = catalogRepository.getById(item.productId)
                    val product = catalogProduct ?: item.productName?.let { snapshotName ->
                        CanonicalProduct(
                            id = item.productId,
                            name = snapshotName,
                            level3Id = item.level3Id ?: 0L,
                            isUserDefined = true,
                        )
                    } ?: throw IllegalStateException("Prodotto non più disponibile nel catalogo")

                    val hasQuantity = item.quantity > 0.0
                    val compatible = compatibleUnitsFor(product)
                        .toMutableList()
                        .apply { if (hasQuantity && item.unit !in this) add(item.unit) }

                    val taxonomy = _uiState.value.taxonomy.ifEmpty {
                        runCatching { catalogRepository.getTaxonomy().first() }.getOrDefault(emptyList())
                    }
                    val overrideLevel3Id = item.level3Id?.takeIf { it != product.level3Id }
                    val overridePath = overrideLevel3Id?.let { categoryPathFor(it, taxonomy) }
                    selectionExpression = product.name

                    _uiState.update {
                        it.copy(
                            taxonomy = taxonomy,
                            selectedProduct = product,
                            searchResults = emptyList(),
                            searchQuery = product.name,
                            compatibleUnits = compatible,
                            // Una voce salvata senza quantità torna con i campi
                            // vuoti, così l'utente può decidere di nuovo.
                            selectedUnit = if (hasQuantity) item.unit else null,
                            quantityText = if (hasQuantity) formatQuantityText(item.quantity) else "",
                            brand = item.brand ?: "",
                            variant = item.variant ?: "",
                            condition = item.condition ?: "",
                            currentStep = 2, // In modifica si parte da step 2 (quantità/unità)
                            errors = emptyMap(),
                            isSaving = false,
                            isCategoryCorrectionVisible = false,
                            categoryCorrectionError = null,
                            categoryCorrectionMessage = null,
                            pendingCategoryCorrection = null,
                            pendingCategoryAssignment = null,
                            correctedCategoryPath = overridePath,
                            correctedLevel3Id = overrideLevel3Id,
                            assignedLevel3Id = null,
                        )
                    }
                } catch (e: Exception) {
                    _uiState.update { it.copy(errors = it.errors + ("product" to "Errore caricamento prodotto: ${e.message}")) }
                }
            }
        }
    }

    private fun initializeVoiceNewProductHandoff(command: ParsedCommand?) {
        cancelNewProductJobs()
        hasUserToggledCategoryEditor = false
        val rawName = command?.productName?.trim().orEmpty()
        val prefillName = if (rawName.isNotEmpty()) {
            ProductNameNormalizer.capitalizeFirstWord(rawName)
        } else {
            ""
        }
        val quantityText = command?.quantity?.let(::formatQuantityText).orEmpty()
        val brand = command?.brand?.trim().orEmpty()
        val variant = command?.variant?.trim().orEmpty()
        val condition = command?.condition?.trim().orEmpty()

        pendingVoicePrefill = VoicePrefill(
            quantityText = quantityText,
            unit = command?.unit,
            variant = variant,
            brand = brand,
            condition = condition,
        )

        val expectInitialAutoCategorization =
            initialSuggestedLevel3Id != null ||
                (categorySuggestionEngine != null && prefillName.isNotBlank())

        _uiState.update {
            it.copy(
                searchQuery = prefillName,
                newProductName = prefillName,
                isNewProductFormVisible = true,
                newProductLevel1Id = null,
                newProductLevel2Id = null,
                newProductLevel3Id = null,
                newProductError = null,
                duplicateCandidate = null,
                isCreatingProduct = false,
                isLevel3ProposalVisible = false,
                newLevel3Name = "",
                level3ProposalError = null,
                duplicateLevel3Candidate = null,
                isCreatingLevel3 = false,
                categorySuggestions = emptyList(),
                topSuggestionConfidence = SuggestionConfidence.LOW,
                suggestedCategoryExamples = emptyList(),
                selectedCategorySourceLabel = null,
                isNewProductCategoryExpanded = !expectInitialAutoCategorization,
                hasUserChosenNewProductCategory = false,
                similarProductQuery = "",
                similarProductResults = emptyList(),
                isSearchingSimilarProducts = false,
                quantityText = quantityText,
                brand = brand,
                variant = variant,
                condition = condition,
            )
        }

        newProductInitializationJob = viewModelScope.launch {
            val levels = _uiState.value.taxonomy.ifEmpty {
                runCatchingSuspend { catalogRepository.getTaxonomy().first() }.getOrDefault(emptyList())
            }
            val (foodPark, nonFoodPark) = resolveUnclassifiedSuggestions(levels)
            _uiState.update {
                if (!it.isNewProductFormVisible) it
                else it.copy(
                    taxonomy = levels.ifEmpty { it.taxonomy },
                    unclassifiedFoodSuggestion = foodPark,
                    unclassifiedNonFoodSuggestion = nonFoodPark,
                )
            }

            if (initialSuggestedLevel3Id != null) {
                val (l1, l2, l3) = resolveTaxonomyPath(initialSuggestedLevel3Id, levels)
                if (l1 != null && l2 != null && l3 != null) {
                    val examples = if (categorySuggestionEngine != null) {
                        runCatchingSuspend {
                            withContext(ioDispatcher) { categorySuggestionEngine.examplesForLevel3(l3) }
                        }.getOrDefault(emptyList())
                    } else {
                        emptyList()
                    }
                    val suggestionResult = if (categorySuggestionEngine != null && prefillName.isNotBlank()) {
                        runCatchingSuspend {
                            withContext(ioDispatcher) { categorySuggestionEngine.suggest(prefillName) }
                        }.getOrNull()
                    } else {
                        null
                    }
                    _uiState.update { state ->
                        if (!state.isNewProductFormVisible || state.hasUserChosenNewProductCategory) {
                            return@update state
                        }
                        state.copy(
                            newProductLevel1Id = l1,
                            newProductLevel2Id = l2,
                            newProductLevel3Id = l3,
                            suggestedCategoryExamples = examples,
                            categorySuggestions = suggestionResult?.suggestions.orEmpty(),
                            topSuggestionConfidence = suggestionResult?.topConfidence ?: SuggestionConfidence.HIGH,
                            selectedCategorySourceLabel = null,
                            hasUserChosenNewProductCategory = true,
                            isNewProductCategoryExpanded = if (hasUserToggledCategoryEditor) {
                                state.isNewProductCategoryExpanded
                            } else {
                                false
                            },
                        )
                    }
                    return@launch
                }
            }

            if (categorySuggestionEngine != null && prefillName.isNotBlank()) {
                val result = runCatchingSuspend {
                    withContext(ioDispatcher) { categorySuggestionEngine.suggest(prefillName) }
                }.getOrNull()
                if (result != null) {
                    applyAutoSuggestionResult(expectedQuery = prefillName, result = result)
                } else {
                    _uiState.update { state ->
                        if (!state.isNewProductFormVisible || hasUserToggledCategoryEditor) state
                        else state.copy(isNewProductCategoryExpanded = true)
                    }
                }
            } else {
                _uiState.update { state ->
                    if (!state.isNewProductFormVisible || hasUserToggledCategoryEditor) state
                    else state.copy(isNewProductCategoryExpanded = true)
                }
            }
        }
    }

    /**
     * Apre il form già compilato da un comando vocale confermato.
     *
     * Se la frase (prodotto + variante) identifica un solo prodotto, lo
     * seleziona e porta direttamente a quantità/unità. Se è ambigua o non
     * trova nulla, resta sulla ricerca testuale: l'utente sceglie o crea il
     * prodotto. La variante viene applicata alla selezione e non duplicata se
     * è già parte del nome del prodotto (es. "Pane Integrale").
     */
    private fun initializeVoicePrefill(command: ParsedCommand) {
        val productName = command.productName.trim()
        val variant = command.variant?.trim().orEmpty()
        val brand = command.brand?.trim().orEmpty()
        val condition = command.condition?.trim().orEmpty()
        // La variante arriva capitalizzata dal parser (es. "Integrale"), ma
        // la query di ricerca e lo stato del campo sono normalizzati in
        // minuscolo: il confronto con il catalogo resta case-insensitive.
        val fullQuery = listOf(productName, variant)
            .filter { it.isNotBlank() }
            .joinToString(" ")
            .lowercase(Locale.ROOT)
        // Se il comando vocale non esprime una quantità, il campo resta vuoto:
        // non inventiamo un "1" che l'utente non ha detto.
        val quantityText = command.quantity?.let(::formatQuantityText).orEmpty()

        pendingVoicePrefill = VoicePrefill(
            quantityText = quantityText,
            unit = command.unit,
            variant = variant,
            brand = brand,
            condition = condition,
        )

        _uiState.update {
            it.copy(
                searchQuery = fullQuery,
                quantityText = quantityText,
                brand = brand,
                variant = variant,
                condition = condition,
                isLoading = true,
            )
        }
        _searchQuery.value = fullQuery

        viewModelScope.launch {
            val resolution = resolveVoiceProduct(command)
            val query = resolution.query
            val products = resolution.products
            // L'utente può aver già scelto un prodotto, filtrato una categoria
            // o cambiato la ricerca mentre la risoluzione era in corso: in
            // quel caso lo stato più recente vince.
            val current = _uiState.value
            if (current.selectedProduct != null ||
                current.activeCategory != null ||
                current.searchQuery != fullQuery
            ) {
                return@launch
            }
            if (products.size == 1) {
                handleProductSelected(products.first())
            } else {
                _uiState.update {
                    it.copy(
                        searchQuery = query,
                        searchResults = products,
                        categoryResults = emptyList(),
                        activeCategory = null,
                        isLoading = false,
                    )
                }
                _searchQuery.value = query
            }
        }
    }

    /**
     * Le categorie sono un extra: se il repository non le implementa (fake dei
     * test, versioni precedenti) la ricerca dei prodotti deve continuare a
     * funzionare invece di fallire in blocco.
     */
    private fun searchCategoriesSafely(query: String): Flow<List<CatalogCategoryResult>> {
        val flow = try {
            catalogRepository.searchCategories(query)
        } catch (e: Exception) {
            return kotlinx.coroutines.flow.flowOf(emptyList())
        }
        return flow.catch { emit(emptyList()) }
    }

    /** Handle UI events */
    fun onEvent(event: AddItemUiEvent) {
        when (event) {
            is AddItemUiEvent.SearchQueryChanged -> handleSearchQueryChanged(event.query)
            is AddItemUiEvent.ProductSelected -> handleProductSelected(event.product)
            is AddItemUiEvent.CategorySelected -> handleCategorySelected(event.category)
            is AddItemUiEvent.ClearCategoryFilter -> handleClearCategoryFilter()
            is AddItemUiEvent.QuantityChanged -> handleQuantityChanged(event.quantityText)
            is AddItemUiEvent.ClearQuantityAndUnit -> handleClearQuantityAndUnit()
            is AddItemUiEvent.UnitChanged -> handleUnitChanged(event.unit)
            is AddItemUiEvent.BrandChanged -> handleBrandChanged(event.brand)
            is AddItemUiEvent.VariantChanged -> handleVariantChanged(event.variant)
            is AddItemUiEvent.ConditionChanged -> handleConditionChanged(event.condition)
            is AddItemUiEvent.NextStep -> handleNextStep()
            is AddItemUiEvent.PreviousStep -> handlePreviousStep()
            is AddItemUiEvent.Confirm -> handleConfirm()
            is AddItemUiEvent.Cancel -> handleCancel()
            is AddItemUiEvent.Reset -> handleReset()
            is AddItemUiEvent.ShowNewProductForm -> handleShowNewProductForm()
            is AddItemUiEvent.HideNewProductForm -> handleHideNewProductForm()
            is AddItemUiEvent.NewProductNameChanged -> handleNewProductNameChanged(event.name)
            is AddItemUiEvent.NewProductLevel1Selected -> handleNewProductLevel1Selected(event.level1Id)
            is AddItemUiEvent.NewProductLevel2Selected -> handleNewProductLevel2Selected(event.level2Id)
            is AddItemUiEvent.NewProductLevel3Selected -> handleNewProductLevel3Selected(event.level3Id)
            is AddItemUiEvent.CreateNewProduct -> handleCreateNewProduct()
            is AddItemUiEvent.ConfirmDuplicateProduct -> handleConfirmDuplicate()
            is AddItemUiEvent.DismissDuplicateWarning -> handleDismissDuplicateWarning()
            is AddItemUiEvent.ShowLevel3Proposal -> handleShowLevel3Proposal()
            is AddItemUiEvent.HideLevel3Proposal -> handleHideLevel3Proposal()
            is AddItemUiEvent.NewLevel3NameChanged -> handleNewLevel3NameChanged(event.name)
            is AddItemUiEvent.CreateNewLevel3 -> handleCreateNewLevel3()
            is AddItemUiEvent.ConfirmDuplicateLevel3 -> handleConfirmDuplicateLevel3()
            is AddItemUiEvent.DismissDuplicateLevel3Warning -> handleDismissDuplicateLevel3Warning()
            is AddItemUiEvent.NewProductAlternativeChipSelected ->
                handleNewProductAlternativeChipSelected(event.suggestion)
            is AddItemUiEvent.ToggleNewProductCategoryEditor -> handleToggleNewProductCategoryEditor()
            is AddItemUiEvent.SimilarProductQueryChanged ->
                handleSimilarProductQueryChanged(event.query)
            is AddItemUiEvent.SimilarProductSelected -> handleSimilarProductSelected(event.product)
            is AddItemUiEvent.ClearSimilarProductSearch -> handleClearSimilarProductSearch()
            is AddItemUiEvent.NewProductParkUnclassifiedSelected ->
                handleNewProductParkUnclassifiedSelected(event.isFood)
            is AddItemUiEvent.ShowCategoryCorrection -> handleShowCategoryCorrection()
            is AddItemUiEvent.HideCategoryCorrection -> handleHideCategoryCorrection()
            is AddItemUiEvent.CategoryCorrectionLevel1Selected ->
                handleCategoryCorrectionLevel1Selected(event.level1Id)
            is AddItemUiEvent.CategoryCorrectionLevel2Selected ->
                handleCategoryCorrectionLevel2Selected(event.level2Id)
            is AddItemUiEvent.CategoryCorrectionLevel3Selected ->
                handleCategoryCorrectionLevel3Selected(event.level3Id)
            is AddItemUiEvent.CategoryCorrectionExpressionChanged ->
                handleCategoryCorrectionExpressionChanged(event.expression)
            is AddItemUiEvent.ApplyCategoryCorrection -> handleApplyCategoryCorrection()
            AddItemUiEvent.ToggleEditCategoryEditor -> _uiState.update {
                it.copy(isNewProductCategoryExpanded = !it.isNewProductCategoryExpanded)
            }
            is AddItemUiEvent.EditCategorySuggestionSelected -> selectEditCategory(event.suggestion.level3Id)
            is AddItemUiEvent.EditCategorySimilarQueryChanged -> searchEditCategory(event.query)
            is AddItemUiEvent.EditCategorySimilarSelected -> selectEditCategory(event.product.level3Id, "Da: ${event.product.name}")
            is AddItemUiEvent.EditCategoryParkSelected -> {
                val suggestion = findUnclassifiedSuggestionFromTaxonomy(event.isFood, _uiState.value.taxonomy)
                if (suggestion != null) selectEditCategory(suggestion.level3Id, "Classifica dopo")
            }
            is AddItemUiEvent.ConfirmRememberCategory -> handleConfirmRememberCategory()
            is AddItemUiEvent.DismissRememberCategory -> handleDismissRememberCategory()
            is AddItemUiEvent.ResolveDuplicate -> handleResolveDuplicate(event.option)
            is AddItemUiEvent.DismissDuplicateResolution -> handleDismissDuplicateResolution()
        }
    }

    private fun handleSearchQueryChanged(query: String) {
        _uiState.update {
            it.copy(
                searchQuery = query,
                errors = emptyMap(),
                // Digitare esce dal filtro categoria e riprende la ricerca.
                activeCategory = null,
                categoryResults = emptyList(),
            )
        }
        _searchQuery.value = query
    }

    /**
     * L'utente ha scelto una categoria dai risultati: la lista mostra i
     * prodotti della categoria (già ordinati per nome dal repository).
     */
    private fun handleCategorySelected(category: CatalogCategoryResult) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errors = emptyMap()) }
            try {
                val products = catalogRepository.getByLevel3(category.id)
                _uiState.update {
                    it.copy(
                        searchResults = products,
                        categoryResults = emptyList(),
                        activeCategory = category,
                        isLoading = false,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errors = it.errors + ("search" to (e.message ?: "Errore ricerca")),
                    )
                }
            }
        }
    }

    /** Rimuove il filtro categoria e riesegue la ricerca testuale corrente. */
    private fun handleClearCategoryFilter() {
        val snapshot = _uiState.value
        _uiState.update {
            it.copy(
                activeCategory = null,
                searchResults = emptyList(),
                categoryResults = emptyList(),
            )
        }
        if (snapshot.searchQuery.trim().length < 2) return
        viewModelScope.launch {
            try {
                val products = catalogRepository.search(snapshot.searchQuery).first()
                val categories = catalogRepository.searchCategories(snapshot.searchQuery).first()
                _uiState.update {
                    // Se nel frattempo l'utente ha cambiato query o riaperto
                    // un filtro, lo stato più recente vince.
                    if (it.searchQuery == snapshot.searchQuery && it.activeCategory == null) {
                        it.copy(
                            searchResults = sortProductsByRelevance(products, snapshot.searchQuery),
                            categoryResults = categories,
                        )
                    } else {
                        it
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(errors = it.errors + ("search" to (e.message ?: "Errore ricerca")))
                }
            }
        }
    }

    private fun handleProductSelected(product: CanonicalProduct) {
        // Le unità arrivano già risolte dal repository; il resolver è il
        // fallback per i repository fake e per i prodotti legacy senza metadati.
        val compatible = compatibleUnitsFor(product)

        // L'ordine è significativo: il resolver mette per primo il default
        // merceologico (kg per pasta/carne, L per bevande, pz per le uova).
        val defaultUnit = compatible.first()

        // Precompilazione vocale: si applica una sola volta, alla prima
        // selezione del prodotto (match univoco o tap dell'utente).
        val voice = pendingVoicePrefill
        pendingVoicePrefill = null
        val expression = _uiState.value.searchQuery.trim().ifBlank { product.name }
        selectionExpression = expression
        val quantityText = voice?.quantityText.orEmpty()
        // La selezione manuale parte senza unità. Se invece la voce ha già
        // indicato una quantità ma non l'unità, usiamo il default merceologico.
        val selectedUnit = voice?.unit?.takeIf { it in compatible }
            ?: defaultUnit.takeIf { quantityText.isNotBlank() }
        val voiceVariant = voice?.variant?.trim().orEmpty()
        val variant = voiceVariant
            .takeIf { it.isNotBlank() }
            ?.takeIf { !productNameContains(product.name, it) }
            .orEmpty()
        val brand = voice?.brand?.trim().orEmpty()
        val condition = voice?.condition?.trim().orEmpty()

        _uiState.update {
            it.copy(
                selectedProduct = product,
                searchResults = emptyList(),
                categoryResults = emptyList(),
                activeCategory = null,
                searchQuery = product.name,
                compatibleUnits = compatible,
                selectedUnit = selectedUnit,
                quantityText = quantityText,
                // Gli attributi appartengono alla voce: non trascinarli da un
                // prodotto selezionato in precedenza. La precompilazione con
                // l'ultimo uso dello stesso prodotto avviene subito dopo.
                brand = brand,
                variant = variant,
                condition = condition,
                currentStep = 2,
                isLoading = false,
                isSaving = false,
                errors = emptyMap(),
                isCategoryCorrectionVisible = false,
                categoryCorrectionError = null,
                categoryCorrectionMessage = null,
                pendingCategoryCorrection = null,
                pendingCategoryAssignment = null,
                correctedCategoryPath = null,
                correctedLevel3Id = null,
                assignedLevel3Id = null,
            )
        }
        prefillLastAttributes(
            product = product,
            allowVariantHistory = voiceVariant.isBlank(),
        )
        applyLearnedCategoryIfAny(product, expression)
    }

    private fun applyLearnedCategoryIfAny(product: CanonicalProduct, expression: String) {
        val assigner = assignCategoryUseCase ?: return
        viewModelScope.launch {
            try {
                var assignment = assigner(product, expression)
                if (assignment.source != AssignmentSource.LEARNED &&
                    !expression.equals(product.name, ignoreCase = true)
                ) {
                    assignment = assigner(product, product.name)
                }
                if (assignment.source != AssignmentSource.LEARNED) return@launch

                val taxonomy = _uiState.value.taxonomy.ifEmpty {
                    runCatching { catalogRepository.getTaxonomy().first() }.getOrDefault(emptyList())
                }
                val learnedLevel3Id = assignment.suggestedLevel3Id
                val learnedPath = categoryPathFor(learnedLevel3Id, taxonomy)
                _uiState.update { state ->
                    if (state.selectedProduct?.id != product.id || state.correctedLevel3Id != null) {
                        return@update state
                    }
                    state.copy(
                        taxonomy = taxonomy.ifEmpty { state.taxonomy },
                        assignedLevel3Id = learnedLevel3Id,
                        correctedCategoryPath = learnedPath,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Assegnazione best-effort: resta valida la categoria di default.
            }
        }
    }

    /** True se [productName] contiene già [value] (es. variante nel nome). */
    private fun productNameContains(productName: String, value: String): Boolean {
        val normalizedName = ProductNameNormalizer.normalize(productName)
        val normalizedValue = ProductNameNormalizer.normalize(value)
        return normalizedValue.isNotEmpty() && normalizedName.contains(normalizedValue)
    }

    private fun duplicateAttributeCompatible(existing: String?, incoming: String?): Boolean =
        existing.isNullOrBlank() || incoming.isNullOrBlank() ||
            ProductNameNormalizer.normalize(existing) == ProductNameNormalizer.normalize(incoming)

    private fun compatibleUnitsFor(product: CanonicalProduct): List<StandardUnit> {
        val resolved = product.compatibleUnits
            .ifEmpty { ProductUnitResolver.forProduct(product) }
        return resolved.ifEmpty { listOf(StandardUnit.PIECE) }
    }

    // ---- Story 7.1 + Story 2: creazione prodotto canonico user-defined ----

    private fun handleShowNewProductForm() {
        cancelNewProductJobs()
        hasUserToggledCategoryEditor = false
        val prefill = _uiState.value.searchQuery.trim()
        val expectAutoSuggestion = categorySuggestionEngine != null && prefill.isNotBlank()
        _uiState.update {
            it.copy(
                isNewProductFormVisible = true,
                newProductName = prefill,
                newProductLevel1Id = null,
                newProductLevel2Id = null,
                newProductLevel3Id = null,
                newProductError = null,
                duplicateCandidate = null,
                isCreatingProduct = false,
                isLevel3ProposalVisible = false,
                newLevel3Name = "",
                level3ProposalError = null,
                duplicateLevel3Candidate = null,
                isCreatingLevel3 = false,
                categorySuggestions = emptyList(),
                topSuggestionConfidence = SuggestionConfidence.LOW,
                suggestedCategoryExamples = emptyList(),
                selectedCategorySourceLabel = null,
                isNewProductCategoryExpanded = !expectAutoSuggestion,
                hasUserChosenNewProductCategory = false,
                similarProductQuery = "",
                similarProductResults = emptyList(),
                isSearchingSimilarProducts = false,
                unclassifiedFoodSuggestion = null,
                unclassifiedNonFoodSuggestion = null,
            )
        }
        newProductInitializationJob = viewModelScope.launch {
            val levels = try {
                catalogRepository.getTaxonomy().first()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        newProductError = "Errore durante il caricamento delle categorie",
                        isNewProductCategoryExpanded = true,
                    )
                }
                return@launch
            }
            val (foodPark, nonFoodPark) = resolveUnclassifiedSuggestions(levels)
            _uiState.update { state ->
                if (!state.isNewProductFormVisible) state
                else state.copy(
                    taxonomy = levels,
                    unclassifiedFoodSuggestion = foodPark,
                    unclassifiedNonFoodSuggestion = nonFoodPark,
                )
            }
            if (expectAutoSuggestion) {
                val result = runCatchingSuspend {
                    withContext(ioDispatcher) { categorySuggestionEngine!!.suggest(prefill) }
                }.getOrNull()
                if (result != null) {
                    applyAutoSuggestionResult(expectedQuery = prefill, result = result)
                } else {
                    _uiState.update { state ->
                        if (!state.isNewProductFormVisible || hasUserToggledCategoryEditor) state
                        else state.copy(isNewProductCategoryExpanded = true)
                    }
                }
            }
        }
    }

    private fun handleHideNewProductForm() {
        cancelNewProductJobs()
        hasUserToggledCategoryEditor = false
        _uiState.update {
            it.copy(
                isNewProductFormVisible = false,
                newProductError = null,
                duplicateCandidate = null,
                isCreatingProduct = false,
                isLevel3ProposalVisible = false,
                newLevel3Name = "",
                level3ProposalError = null,
                duplicateLevel3Candidate = null,
                isCreatingLevel3 = false,
                categorySuggestions = emptyList(),
                topSuggestionConfidence = SuggestionConfidence.LOW,
                suggestedCategoryExamples = emptyList(),
                selectedCategorySourceLabel = null,
                isNewProductCategoryExpanded = true,
                hasUserChosenNewProductCategory = false,
                similarProductQuery = "",
                similarProductResults = emptyList(),
                isSearchingSimilarProducts = false,
                unclassifiedFoodSuggestion = null,
                unclassifiedNonFoodSuggestion = null,
            )
        }
    }

    private fun handleNewProductNameChanged(name: String) {
        _uiState.update {
            if (it.isNewProductFormVisible && categorySuggestionEngine != null && !it.hasUserChosenNewProductCategory) {
                it.copy(
                    newProductName = name,
                    newProductError = null,
                    newProductLevel1Id = null,
                    newProductLevel2Id = null,
                    newProductLevel3Id = null,
                    categorySuggestions = emptyList(),
                    topSuggestionConfidence = SuggestionConfidence.LOW,
                    suggestedCategoryExamples = emptyList(),
                )
            } else it.copy(newProductName = name, newProductError = null)
        }
        val state = _uiState.value
        if (!state.isNewProductFormVisible || categorySuggestionEngine == null) return
        if (state.hasUserChosenNewProductCategory) return

        newProductSuggestionJob?.cancel()
        val trimmed = name.trim()
        if (trimmed.isEmpty()) {
            _uiState.update { current ->
                if (current.hasUserChosenNewProductCategory) {
                    current
                } else {
                    current.copy(
                        categorySuggestions = emptyList(),
                        topSuggestionConfidence = SuggestionConfidence.LOW,
                        suggestedCategoryExamples = emptyList(),
                        newProductLevel1Id = null,
                        newProductLevel2Id = null,
                        newProductLevel3Id = null,
                        selectedCategorySourceLabel = null,
                        isNewProductCategoryExpanded = if (hasUserToggledCategoryEditor) {
                            current.isNewProductCategoryExpanded
                        } else {
                            true
                        },
                    )
                }
            }
            return
        }

        newProductSuggestionJob = viewModelScope.launch {
            delay(SUGGESTION_DEBOUNCE_MS)
            val result = runCatchingSuspend {
                withContext(ioDispatcher) { categorySuggestionEngine.suggest(trimmed) }
            }.getOrNull() ?: return@launch
            applyAutoSuggestionResult(expectedQuery = name, result = result)
        }
    }

    private fun handleNewProductLevel1Selected(level1Id: Long) {
        // La UI disabilita i dropdown durante le creazioni; la guardia evita
        // che un evento programmatico azzeri `isCreatingLevel3` a metà scrittura.
        if (_uiState.value.isCreatingLevel3 || _uiState.value.isCreatingProduct) return
        newProductSuggestionJob?.cancel()
        level3ExamplesJob?.cancel()
        _uiState.update {
            it.copy(
                newProductLevel1Id = level1Id,
                newProductLevel2Id = null,
                newProductLevel3Id = null,
                newProductError = null,
                isLevel3ProposalVisible = false,
                newLevel3Name = "",
                level3ProposalError = null,
                duplicateLevel3Candidate = null,
                isCreatingLevel3 = false,
                hasUserChosenNewProductCategory = true,
                selectedCategorySourceLabel = null,
                suggestedCategoryExamples = emptyList(),
                isNewProductCategoryExpanded = true,
            )
        }
    }

    private fun handleNewProductLevel2Selected(level2Id: Long) {
        // Vedi `handleNewProductLevel1Selected`: non azzerare le guardie di
        // creazione mentre una scrittura è in corso.
        if (_uiState.value.isCreatingLevel3 || _uiState.value.isCreatingProduct) return
        newProductSuggestionJob?.cancel()
        level3ExamplesJob?.cancel()
        _uiState.update {
            it.copy(
                newProductLevel2Id = level2Id,
                newProductLevel3Id = null,
                newProductError = null,
                isLevel3ProposalVisible = false,
                newLevel3Name = "",
                level3ProposalError = null,
                duplicateLevel3Candidate = null,
                isCreatingLevel3 = false,
                hasUserChosenNewProductCategory = true,
                selectedCategorySourceLabel = null,
                suggestedCategoryExamples = emptyList(),
                isNewProductCategoryExpanded = true,
            )
        }
    }

    private fun handleNewProductLevel3Selected(level3Id: Long) {
        if (_uiState.value.isCreatingLevel3 || _uiState.value.isCreatingProduct) return
        newProductSuggestionJob?.cancel()
        level3ExamplesJob?.cancel()
        _uiState.update {
            it.copy(
                newProductLevel3Id = level3Id,
                newProductError = null,
                isLevel3ProposalVisible = false,
                newLevel3Name = "",
                level3ProposalError = null,
                duplicateLevel3Candidate = null,
                hasUserChosenNewProductCategory = true,
                selectedCategorySourceLabel = null,
                suggestedCategoryExamples = emptyList(),
            )
        }
        loadExamplesForLevel3(level3Id)
    }

    private fun handleNewProductAlternativeChipSelected(suggestion: CategorySuggestion) {
        if (_uiState.value.isCreatingLevel3 || _uiState.value.isCreatingProduct) return
        newProductSuggestionJob?.cancel()
        level3ExamplesJob?.cancel()
        val (taxL1, taxL2, taxL3) = resolveTaxonomyPath(suggestion.level3Id, _uiState.value.taxonomy)
        val resolvedL3 = taxL3 ?: suggestion.level3Id
        _uiState.update {
            it.copy(
                newProductLevel1Id = taxL1 ?: suggestion.level1Id,
                newProductLevel2Id = taxL2 ?: suggestion.level2Id,
                newProductLevel3Id = resolvedL3,
                suggestedCategoryExamples = suggestion.exampleProducts,
                selectedCategorySourceLabel = null,
                hasUserChosenNewProductCategory = true,
                newProductError = null,
                isLevel3ProposalVisible = false,
                newLevel3Name = "",
                level3ProposalError = null,
                duplicateLevel3Candidate = null,
            )
        }
        if (suggestion.exampleProducts.isEmpty()) {
            loadExamplesForLevel3(resolvedL3)
        }
    }

    private fun handleToggleNewProductCategoryEditor() {
        hasUserToggledCategoryEditor = true
        _uiState.update { it.copy(isNewProductCategoryExpanded = !it.isNewProductCategoryExpanded) }
    }

    private fun handleSimilarProductQueryChanged(query: String) {
        _uiState.update { it.copy(similarProductQuery = query) }
        similarProductSearchJob?.cancel()
        val trimmed = query.trim()
        if (trimmed.length < 2) {
            _uiState.update {
                it.copy(similarProductResults = emptyList(), isSearchingSimilarProducts = false)
            }
            return
        }
        _uiState.update { it.copy(isSearchingSimilarProducts = true) }
        similarProductSearchJob = viewModelScope.launch {
            delay(SUGGESTION_DEBOUNCE_MS)
            val results = runCatchingSuspend {
                withContext(ioDispatcher) {
                    categorySuggestionEngine?.searchSimilarProducts(trimmed)
                        ?: sortProductsByRelevance(
                            catalogRepository.search(trimmed).first(),
                            trimmed,
                        ).take(CategorySuggestionEngine.DEFAULT_SIMILAR_LIMIT)
                }
            }.getOrDefault(emptyList())
            _uiState.update { state ->
                if (!state.isNewProductFormVisible || state.similarProductQuery != query) {
                    return@update state
                }
                state.copy(
                    similarProductResults = results,
                    isSearchingSimilarProducts = false,
                )
            }
        }
    }

    private fun handleSimilarProductSelected(product: CanonicalProduct) {
        if (_uiState.value.isCreatingLevel3 || _uiState.value.isCreatingProduct) return
        newProductSuggestionJob?.cancel()
        similarProductSearchJob?.cancel()
        level3ExamplesJob?.cancel()

        val (taxL1, taxL2, taxL3) = resolveTaxonomyPath(product.level3Id, _uiState.value.taxonomy)
        val resolvedL1 = taxL1 ?: product.level1Id
        val resolvedL2 = taxL2 ?: product.level2Id
        val resolvedL3 = taxL3 ?: product.level3Id
        val pathReady = resolvedL1 != null && resolvedL2 != null

        _uiState.update {
            it.copy(
                newProductLevel1Id = resolvedL1,
                newProductLevel2Id = resolvedL2,
                newProductLevel3Id = resolvedL3,
                suggestedCategoryExamples = emptyList(),
                selectedCategorySourceLabel = "Da: ${product.name}",
                hasUserChosenNewProductCategory = true,
                isNewProductCategoryExpanded = if (pathReady) false else it.isNewProductCategoryExpanded,
                similarProductQuery = "",
                similarProductResults = emptyList(),
                isSearchingSimilarProducts = false,
                newProductError = null,
                isLevel3ProposalVisible = false,
                newLevel3Name = "",
                level3ProposalError = null,
                duplicateLevel3Candidate = null,
            )
        }

        level3ExamplesJob = viewModelScope.launch {
            if (categorySuggestionEngine != null) {
                val fromEngine = runCatchingSuspend {
                    withContext(ioDispatcher) { categorySuggestionEngine.suggestFromProduct(product) }
                }.getOrNull()
                if (fromEngine != null) {
                    _uiState.update { state ->
                        if (!state.isNewProductFormVisible || state.newProductLevel3Id != product.level3Id) {
                            return@update state
                        }
                        state.copy(
                            newProductLevel1Id = state.newProductLevel1Id ?: fromEngine.level1Id,
                            newProductLevel2Id = state.newProductLevel2Id ?: fromEngine.level2Id,
                            newProductLevel3Id = fromEngine.level3Id,
                            suggestedCategoryExamples = fromEngine.exampleProducts,
                            isNewProductCategoryExpanded = false,
                        )
                    }
                    return@launch
                }
            }

            val levels = _uiState.value.taxonomy.ifEmpty {
                runCatchingSuspend { catalogRepository.getTaxonomy().first() }.getOrDefault(emptyList())
            }
            val (fallbackL1, fallbackL2, fallbackL3) = resolveTaxonomyPath(product.level3Id, levels)
            val finalL3 = fallbackL3 ?: resolvedL3
            val examples = if (categorySuggestionEngine != null) {
                runCatchingSuspend {
                    withContext(ioDispatcher) { categorySuggestionEngine.examplesForLevel3(finalL3) }
                }.getOrDefault(emptyList())
            } else {
                runCatchingSuspend {
                    withContext(ioDispatcher) {
                        catalogRepository.getAllProducts()
                            .asSequence()
                            .filter { it.level3Id == finalL3 && it.id != product.id }
                            .map { it.name }
                            .distinct()
                            .take(CategorySuggestionEngine.MAX_EXAMPLES)
                            .toList()
                    }
                }.getOrDefault(emptyList())
            }
            _uiState.update { state ->
                if (!state.isNewProductFormVisible || state.newProductLevel3Id != product.level3Id) {
                    return@update state
                }
                state.copy(
                    taxonomy = levels.ifEmpty { state.taxonomy },
                    newProductLevel1Id = state.newProductLevel1Id ?: fallbackL1,
                    newProductLevel2Id = state.newProductLevel2Id ?: fallbackL2,
                    suggestedCategoryExamples = examples,
                    isNewProductCategoryExpanded = if ((state.newProductLevel1Id ?: fallbackL1) != null &&
                        (state.newProductLevel2Id ?: fallbackL2) != null
                    ) {
                        false
                    } else {
                        state.isNewProductCategoryExpanded
                    },
                )
            }
        }
    }

    private fun handleClearSimilarProductSearch() {
        similarProductSearchJob?.cancel()
        _uiState.update {
            it.copy(
                similarProductQuery = "",
                similarProductResults = emptyList(),
                isSearchingSimilarProducts = false,
            )
        }
    }

    private fun handleNewProductParkUnclassifiedSelected(isFood: Boolean) {
        if (_uiState.value.isCreatingLevel3 || _uiState.value.isCreatingProduct) return
        newProductSuggestionJob?.cancel()
        level3ExamplesJob?.cancel()

        val state = _uiState.value
        val cached = if (isFood) state.unclassifiedFoodSuggestion else state.unclassifiedNonFoodSuggestion
        val direct = cached ?: findUnclassifiedSuggestionFromTaxonomy(isFood, state.taxonomy)
        if (direct != null) {
            applyUnclassifiedParkSelection(direct)
            return
        }

        level3ExamplesJob = viewModelScope.launch {
            val levels = _uiState.value.taxonomy.ifEmpty {
                runCatchingSuspend { catalogRepository.getTaxonomy().first() }.getOrDefault(emptyList())
            }
            val resolved = if (categorySuggestionEngine != null) {
                runCatchingSuspend {
                    withContext(ioDispatcher) { categorySuggestionEngine.resolveUnclassifiedSuggestion(isFood) }
                }.getOrNull()
            } else {
                null
            } ?: findUnclassifiedSuggestionFromTaxonomy(isFood, levels)

            if (resolved != null && _uiState.value.isNewProductFormVisible) {
                _uiState.update { it.copy(taxonomy = levels.ifEmpty { it.taxonomy }) }
                applyUnclassifiedParkSelection(resolved)
            }
        }
    }

    private fun applyUnclassifiedParkSelection(suggestion: CategorySuggestion) {
        val (taxL1, taxL2, taxL3) = resolveTaxonomyPath(suggestion.level3Id, _uiState.value.taxonomy)
        _uiState.update {
            if (!it.isNewProductFormVisible) return@update it
            it.copy(
                newProductLevel1Id = taxL1 ?: suggestion.level1Id,
                newProductLevel2Id = taxL2 ?: suggestion.level2Id,
                newProductLevel3Id = taxL3 ?: suggestion.level3Id,
                suggestedCategoryExamples = suggestion.exampleProducts,
                selectedCategorySourceLabel = "Classifica dopo",
                hasUserChosenNewProductCategory = true,
                isNewProductCategoryExpanded = false,
                newProductError = null,
                isLevel3ProposalVisible = false,
                newLevel3Name = "",
                level3ProposalError = null,
                duplicateLevel3Candidate = null,
            )
        }
    }

    private fun applyAutoSuggestionResult(
        expectedQuery: String,
        result: CategorySuggestionResult,
    ) {
        _uiState.update { state ->
            if (!state.isNewProductFormVisible ||
                state.hasUserChosenNewProductCategory ||
                state.newProductName.trim() != expectedQuery.trim()
            ) {
                return@update state
            }
            val top = result.suggestions.firstOrNull()
            val hasProposal = top != null && result.topConfidence != SuggestionConfidence.LOW
            if (hasProposal) {
                val (taxL1, taxL2, taxL3) = resolveTaxonomyPath(top!!.level3Id, state.taxonomy)
                state.copy(
                    categorySuggestions = result.suggestions,
                    topSuggestionConfidence = result.topConfidence,
                    suggestedCategoryExamples = top.exampleProducts,
                    newProductLevel1Id = taxL1 ?: top.level1Id,
                    newProductLevel2Id = taxL2 ?: top.level2Id,
                    newProductLevel3Id = taxL3 ?: top.level3Id,
                    selectedCategorySourceLabel = null,
                    newProductError = null,
                    isLevel3ProposalVisible = false,
                    newLevel3Name = "",
                    level3ProposalError = null,
                    duplicateLevel3Candidate = null,
                    isNewProductCategoryExpanded = if (hasUserToggledCategoryEditor) {
                        state.isNewProductCategoryExpanded
                    } else {
                        false
                    },
                )
            } else {
                state.copy(
                    categorySuggestions = result.suggestions,
                    topSuggestionConfidence = SuggestionConfidence.LOW,
                    suggestedCategoryExamples = emptyList(),
                    newProductLevel1Id = null,
                    newProductLevel2Id = null,
                    newProductLevel3Id = null,
                    selectedCategorySourceLabel = null,
                    isLevel3ProposalVisible = false,
                    newLevel3Name = "",
                    level3ProposalError = null,
                    duplicateLevel3Candidate = null,
                    isNewProductCategoryExpanded = if (hasUserToggledCategoryEditor) {
                        state.isNewProductCategoryExpanded
                    } else {
                        true
                    },
                )
            }
        }
    }

    private fun loadExamplesForLevel3(level3Id: Long) {
        if (categorySuggestionEngine == null) return
        level3ExamplesJob = viewModelScope.launch {
            val examples = runCatchingSuspend {
                withContext(ioDispatcher) { categorySuggestionEngine.examplesForLevel3(level3Id) }
            }.getOrDefault(emptyList())
            _uiState.update { state ->
                if (!state.isNewProductFormVisible || state.newProductLevel3Id != level3Id) {
                    return@update state
                }
                state.copy(suggestedCategoryExamples = examples)
            }
        }
    }

    private suspend fun resolveUnclassifiedSuggestions(
        taxonomy: List<TaxonomyLevel>,
    ): Pair<CategorySuggestion?, CategorySuggestion?> {
        val food = if (categorySuggestionEngine != null) {
            runCatchingSuspend {
                withContext(ioDispatcher) { categorySuggestionEngine.resolveUnclassifiedSuggestion(isFood = true) }
            }.getOrNull()
        } else {
            null
        } ?: findUnclassifiedSuggestionFromTaxonomy(isFood = true, taxonomy = taxonomy)

        val nonFood = if (categorySuggestionEngine != null) {
            runCatchingSuspend {
                withContext(ioDispatcher) { categorySuggestionEngine.resolveUnclassifiedSuggestion(isFood = false) }
            }.getOrNull()
        } else {
            null
        } ?: findUnclassifiedSuggestionFromTaxonomy(isFood = false, taxonomy = taxonomy)

        return food to nonFood
    }

    private fun findUnclassifiedSuggestionFromTaxonomy(
        isFood: Boolean,
        taxonomy: List<TaxonomyLevel>,
    ): CategorySuggestion? {
        val targetName = if (isFood) {
            SemanticCategoryLexicon.FOOD_UNCLASSIFIED_LEVEL3_NAME
        } else {
            SemanticCategoryLexicon.NON_FOOD_UNCLASSIFIED_LEVEL3_NAME
        }
        val level3 = taxonomy.filterIsInstance<TaxonomyLevel.Level3>()
            .firstOrNull { it.name.equals(targetName, ignoreCase = true) }
            ?: return null
        val level2 = taxonomy.filterIsInstance<TaxonomyLevel.Level2>()
            .firstOrNull { it.id == level3.level2Id }
            ?: return null
        val level1 = taxonomy.filterIsInstance<TaxonomyLevel.Level1>()
            .firstOrNull { it.id == level2.level1Id }
            ?: return null
        return CategorySuggestion(
            level1Id = level1.id,
            level1Name = level1.name,
            level2Id = level2.id,
            level2Name = level2.name,
            level3Id = level3.id,
            level3Name = level3.name,
            confidence = SuggestionConfidence.HIGH,
            score = 1.0,
            reason = SuggestionReason.TAXONOMY_NAME_MATCH,
            exampleProducts = emptyList(),
        )
    }

    private fun resolveTaxonomyPath(
        level3Id: Long,
        taxonomy: List<TaxonomyLevel>,
    ): Triple<Long?, Long?, Long?> {
        val level3 = taxonomy.filterIsInstance<TaxonomyLevel.Level3>()
            .firstOrNull { it.id == level3Id }
            ?: return Triple(null, null, null)
        val level2 = taxonomy.filterIsInstance<TaxonomyLevel.Level2>()
            .firstOrNull { it.id == level3.level2Id }
        val level1 = level2?.let { l2 ->
            taxonomy.filterIsInstance<TaxonomyLevel.Level1>()
                .firstOrNull { it.id == l2.level1Id }
        }
        return Triple(level1?.id, level2?.id, level3.id)
    }

    private fun cancelNewProductJobs() {
        newProductInitializationJob?.cancel()
        newProductInitializationJob = null
        newProductSuggestionJob?.cancel()
        newProductSuggestionJob = null
        similarProductSearchJob?.cancel()
        similarProductSearchJob = null
        level3ExamplesJob?.cancel()
        level3ExamplesJob = null
    }

    private suspend fun <T> runCatchingSuspend(block: suspend () -> T): Result<T> =
        try {
            Result.success(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }

    private fun handleCreateNewProduct() {
        val state = _uiState.value
        // Guardia di rientranza: due eventi ravvicinati (doppio tap prima della
        // recomposition) inserirebbero due prodotti identici. Blocca anche la
        // creazione mentre è in corso quella di un Livello 3 (Story 7.2).
        if (state.isCreatingProduct || state.isCreatingLevel3) return
        val name = state.newProductName.trim()
        val level3Id = state.newProductLevel3Id

        if (name.isEmpty()) {
            _uiState.update { it.copy(newProductError = "Inserisci il nome del prodotto") }
            return
        }
        if (state.newProductLevel1Id == null ||
            state.newProductLevel2Id == null ||
            level3Id == null
        ) {
            _uiState.update { it.copy(newProductError = "Seleziona Livello 1, Livello 2 e Livello 3") }
            return
        }

        // Evita due dialog contemporanei: la creazione prodotto prende priorità
        // sull'eventuale avviso di duplicato del Livello 3.
        _uiState.update {
            it.copy(
                isCreatingProduct = true,
                newProductError = null,
                duplicateLevel3Candidate = null,
            )
        }
        viewModelScope.launch {
            try {
                handleCreateProductResult(
                    createProductUseCase(name = name, level3Id = level3Id, confirmDuplicate = false)
                )
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isCreatingProduct = false,
                        newProductError = "Errore durante la creazione del prodotto",
                    )
                }
            }
        }
    }

    private fun handleConfirmDuplicate() {
        val state = _uiState.value
        if (state.isCreatingProduct || state.isCreatingLevel3) return
        val level3Id = state.newProductLevel3Id ?: return
        if (state.duplicateCandidate == null) return
        val name = state.newProductName.trim()

        _uiState.update { it.copy(duplicateCandidate = null, isCreatingProduct = true) }
        viewModelScope.launch {
            try {
                handleCreateProductResult(
                    createProductUseCase(name = name, level3Id = level3Id, confirmDuplicate = true)
                )
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isCreatingProduct = false,
                        newProductError = "Errore durante la creazione del prodotto",
                    )
                }
            }
        }
    }

    private fun handleDismissDuplicateWarning() {
        _uiState.update { it.copy(duplicateCandidate = null) }
    }

    /** Gestione comune degli esiti della use case (creazione diretta e conferma duplicato). */
    private fun handleCreateProductResult(result: CreateProductResult) {
        when (result) {
            is CreateProductResult.Created -> {
                cancelNewProductJobs()
                hasUserToggledCategoryEditor = false
                _uiState.update {
                    it.copy(
                        isNewProductFormVisible = false,
                        newProductName = "",
                        newProductLevel1Id = null,
                        newProductLevel2Id = null,
                        newProductLevel3Id = null,
                        newProductError = null,
                        duplicateCandidate = null,
                        isCreatingProduct = false,
                        isLevel3ProposalVisible = false,
                        newLevel3Name = "",
                        level3ProposalError = null,
                        duplicateLevel3Candidate = null,
                        isCreatingLevel3 = false,
                        categorySuggestions = emptyList(),
                        topSuggestionConfidence = SuggestionConfidence.LOW,
                        suggestedCategoryExamples = emptyList(),
                        selectedCategorySourceLabel = null,
                        isNewProductCategoryExpanded = true,
                        hasUserChosenNewProductCategory = false,
                        similarProductQuery = "",
                        similarProductResults = emptyList(),
                        isSearchingSimilarProducts = false,
                        unclassifiedFoodSuggestion = null,
                        unclassifiedNonFoodSuggestion = null,
                    )
                }
                // Riuso: porta allo step 2 e applica le unità della categoria.
                handleProductSelected(result.product)
            }

            is CreateProductResult.Duplicate -> {
                _uiState.update {
                    it.copy(
                        duplicateCandidate = result.candidate,
                        // Un solo dialog alla volta: la conferma prodotto ha
                        // priorità sull'eventuale avviso del Livello 3.
                        duplicateLevel3Candidate = null,
                        isCreatingProduct = false,
                    )
                }
            }

            is CreateProductResult.Invalid -> {
                _uiState.update {
                    it.copy(newProductError = result.message, isCreatingProduct = false)
                }
            }
        }
    }

    // ---- Story 7.2: proposta di un nuovo Livello 3 ----

    private fun handleShowLevel3Proposal() {
        val state = _uiState.value
        if (state.isCreatingLevel3 || state.isCreatingProduct) return
        if (state.newProductLevel2Id == null) return
        _uiState.update {
            it.copy(
                isLevel3ProposalVisible = true,
                newLevel3Name = "",
                level3ProposalError = null,
                duplicateLevel3Candidate = null,
                isCreatingLevel3 = false,
            )
        }
    }

    private fun handleHideLevel3Proposal() {
        if (_uiState.value.isCreatingLevel3 || _uiState.value.isCreatingProduct) return
        _uiState.update {
            it.copy(
                isLevel3ProposalVisible = false,
                newLevel3Name = "",
                level3ProposalError = null,
                duplicateLevel3Candidate = null,
                isCreatingLevel3 = false,
            )
        }
    }

    private fun handleNewLevel3NameChanged(name: String) {
        _uiState.update { it.copy(newLevel3Name = name, level3ProposalError = null) }
    }

    private fun handleCreateNewLevel3() {
        val state = _uiState.value
        // Guardia di rientranza contro il doppio tap e contro la creazione
        // concorrente di un prodotto (stessa guardia di `handleCreateNewProduct`).
        if (state.isCreatingLevel3 || state.isCreatingProduct) return
        val level2Id = state.newProductLevel2Id
        val name = state.newLevel3Name.trim()

        if (level2Id == null) {
            _uiState.update { it.copy(level3ProposalError = "Seleziona il Livello 2") }
            return
        }
        if (name.isEmpty()) {
            _uiState.update {
                it.copy(level3ProposalError = "Inserisci il nome del nuovo Livello 3")
            }
            return
        }

        _uiState.update {
            it.copy(
                isCreatingLevel3 = true,
                level3ProposalError = null,
                duplicateLevel3Candidate = null,
                duplicateCandidate = null,
            )
        }
        viewModelScope.launch {
            try {
                handleCreateLevel3Result(
                    createLevel3UseCase(name = name, level2Id = level2Id, confirmDuplicate = false)
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isCreatingLevel3 = false,
                        level3ProposalError = "Errore durante la creazione del Livello 3",
                    )
                }
            }
        }
    }

    private fun handleConfirmDuplicateLevel3() {
        val state = _uiState.value
        if (state.isCreatingLevel3 || state.isCreatingProduct) return
        val level2Id = state.newProductLevel2Id ?: return
        if (state.duplicateLevel3Candidate == null) return
        val name = state.newLevel3Name.trim()

        _uiState.update { it.copy(duplicateLevel3Candidate = null, isCreatingLevel3 = true) }
        viewModelScope.launch {
            try {
                handleCreateLevel3Result(
                    createLevel3UseCase(name = name, level2Id = level2Id, confirmDuplicate = true)
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isCreatingLevel3 = false,
                        level3ProposalError = "Errore durante la creazione del Livello 3",
                    )
                }
            }
        }
    }

    private fun handleDismissDuplicateLevel3Warning() {
        _uiState.update { it.copy(duplicateLevel3Candidate = null) }
    }

    /**
     * Gestione comune degli esiti della use case (creazione diretta e conferma duplicato).
     *
     * Il risultato può arrivare dopo che l'utente ha chiuso il form o ha
     * cambiato Livello 2: in quel caso va scartato, altrimenti selezionerebbe
     * un Livello 3 appartenente a una categoria non più attiva.
     *
     * Il nuovo L3 viene aggiunto allo snapshot di tassonomia già in stato
     * (il repository lo ha persistito): si evita un reload che potrebbe
     * fallire dopo una scrittura già riuscita.
     */
    private fun handleCreateLevel3Result(result: CreateLevel3Result) {
        val state = _uiState.value
        if (!state.isNewProductFormVisible || !state.isLevel3ProposalVisible) return

        when (result) {
            is CreateLevel3Result.Created -> {
                if (state.newProductLevel2Id != result.level3.level2Id) {
                    _uiState.update { it.copy(isCreatingLevel3 = false) }
                    return
                }
                newProductSuggestionJob?.cancel()
                level3ExamplesJob?.cancel()
                _uiState.update {
                    it.copy(
                        taxonomy = it.taxonomy + result.level3,
                        newProductLevel3Id = result.level3.id,
                        isLevel3ProposalVisible = false,
                        newLevel3Name = "",
                        level3ProposalError = null,
                        duplicateLevel3Candidate = null,
                        isCreatingLevel3 = false,
                        hasUserChosenNewProductCategory = true,
                        selectedCategorySourceLabel = null,
                        suggestedCategoryExamples = emptyList(),
                    )
                }
            }

            is CreateLevel3Result.Duplicate -> {
                if (state.newProductLevel2Id != result.candidate.level2Id) {
                    _uiState.update { it.copy(isCreatingLevel3 = false) }
                    return
                }
                _uiState.update {
                    it.copy(
                        duplicateLevel3Candidate = result.candidate,
                        duplicateCandidate = null,
                        isCreatingLevel3 = false,
                    )
                }
            }

            is CreateLevel3Result.Invalid -> {
                _uiState.update {
                    it.copy(level3ProposalError = result.message, isCreatingLevel3 = false)
                }
            }
        }
    }

    // ---- Story 3.6: correzione categoria + regola appresa ----

    private fun handleShowCategoryCorrection() {
        val state = _uiState.value
        val product = state.selectedProduct ?: return
        if (correctCategoryUseCase == null && !(isEditMode && product.isUserDefined)) {
            _uiState.update {
                it.copy(categoryCorrectionMessage = "Correzione categoria non disponibile")
            }
            return
        }

        val currentLevel3Id = state.correctedLevel3Id ?: state.assignedLevel3Id ?: product.level3Id
        val level3 = state.taxonomy
            .filterIsInstance<TaxonomyLevel.Level3>()
            .firstOrNull { it.id == currentLevel3Id }
        val level2 = level3?.let { selected ->
            state.taxonomy.filterIsInstance<TaxonomyLevel.Level2>()
                .firstOrNull { it.id == selected.level2Id }
        }
        val level1 = level2?.let { selected ->
            state.taxonomy.filterIsInstance<TaxonomyLevel.Level1>()
                .firstOrNull { it.id == selected.level1Id }
        }

        _uiState.update {
            it.copy(
                isCategoryCorrectionVisible = true,
                categoryCorrectionLevel1Id = level1?.id ?: product.level1Id,
                categoryCorrectionLevel2Id = level2?.id ?: product.level2Id,
                categoryCorrectionLevel3Id = level3?.id ?: product.level3Id,
                categoryCorrectionExpression = selectionExpression?.takeIf { expr -> expr.isNotBlank() }
                    ?: state.searchQuery.trim().ifBlank { product.name },
                categoryCorrectionError = null,
                categoryCorrectionMessage = null,
                isNewProductCategoryExpanded = false,
                categorySuggestions = emptyList(),
                topSuggestionConfidence = SuggestionConfidence.LOW,
                suggestedCategoryExamples = emptyList(),
                selectedCategorySourceLabel = "Categoria attuale",
                similarProductQuery = "",
                similarProductResults = emptyList(),
                isSearchingSimilarProducts = false,
            )
        }
        if (isEditMode && product.isUserDefined) {
            editCategoryJob?.cancel()
            editCategoryJob = viewModelScope.launch {
                val result = categorySuggestionEngine?.let { engine ->
                    runCatchingSuspend { withContext(ioDispatcher) { engine.suggest(product.name) } }.getOrNull()
                }
                val (food, nonFood) = resolveUnclassifiedSuggestions(_uiState.value.taxonomy)
                _uiState.update { current ->
                    if (!current.isCategoryCorrectionVisible || current.selectedProduct?.id != product.id) current
                    else current.copy(
                        categorySuggestions = result?.suggestions.orEmpty(),
                        topSuggestionConfidence = result?.topConfidence ?: SuggestionConfidence.LOW,
                        unclassifiedFoodSuggestion = food,
                        unclassifiedNonFoodSuggestion = nonFood,
                    )
                }
            }
        }
    }

    private fun handleHideCategoryCorrection() {
        if (_uiState.value.isSavingCategoryRule) return
        editCategoryJob?.cancel()
        editCategorySearchJob?.cancel()
        _uiState.update {
            it.copy(
                isCategoryCorrectionVisible = false,
                categoryCorrectionError = null,
            )
        }
    }

    private fun handleCategoryCorrectionLevel1Selected(level1Id: Long) {
        editCategorySearchJob?.cancel()
        _uiState.update {
            it.copy(
                categoryCorrectionLevel1Id = level1Id,
                categoryCorrectionLevel2Id = null,
                categoryCorrectionLevel3Id = null,
                selectedCategorySourceLabel = "Categoria selezionata",
                isNewProductCategoryExpanded = true,
                categoryCorrectionError = null,
            )
        }
    }

    private fun handleCategoryCorrectionLevel2Selected(level2Id: Long) {
        editCategorySearchJob?.cancel()
        _uiState.update {
            it.copy(
                categoryCorrectionLevel2Id = level2Id,
                categoryCorrectionLevel3Id = null,
                selectedCategorySourceLabel = "Categoria selezionata",
                isNewProductCategoryExpanded = true,
                categoryCorrectionError = null,
            )
        }
    }

    private fun handleCategoryCorrectionLevel3Selected(level3Id: Long) {
        editCategorySearchJob?.cancel()
        _uiState.update {
            it.copy(
                categoryCorrectionLevel3Id = level3Id,
                selectedCategorySourceLabel = "Categoria selezionata",
                suggestedCategoryExamples = emptyList(),
                categoryCorrectionError = null,
            )
        }
    }

    private fun handleCategoryCorrectionExpressionChanged(expression: String) {
        _uiState.update {
            it.copy(
                categoryCorrectionExpression = expression,
                categoryCorrectionError = null,
            )
        }
    }

    private fun selectEditCategory(level3Id: Long, source: String? = null) {
        val state = _uiState.value
        if (!isEditMode || state.selectedProduct?.isUserDefined != true ||
            !state.isCategoryCorrectionVisible || state.isSavingCategoryRule
        ) return
        val (l1, l2, l3) = resolveTaxonomyPath(level3Id, state.taxonomy)
        if (l1 == null || l2 == null || l3 == null) return
        editCategorySearchJob?.cancel()
        _uiState.update {
            it.copy(
                categoryCorrectionLevel1Id = l1,
                categoryCorrectionLevel2Id = l2,
                categoryCorrectionLevel3Id = l3,
                selectedCategorySourceLabel = source ?: "Categoria selezionata",
                suggestedCategoryExamples = it.categorySuggestions.firstOrNull { s -> s.level3Id == l3 }
                    ?.exampleProducts.orEmpty(),
                isNewProductCategoryExpanded = false,
                similarProductQuery = "",
                similarProductResults = emptyList(),
                isSearchingSimilarProducts = false,
                categoryCorrectionError = null,
            )
        }
    }

    private fun searchEditCategory(query: String) {
        editCategorySearchJob?.cancel()
        _uiState.update {
            it.copy(similarProductQuery = query, similarProductResults = emptyList(),
                isSearchingSimilarProducts = query.trim().length >= 2)
        }
        if (query.trim().length < 2) return
        editCategorySearchJob = viewModelScope.launch {
            delay(SUGGESTION_DEBOUNCE_MS)
            val results = runCatchingSuspend {
                withContext(ioDispatcher) { catalogRepository.search(query.trim()).first() }
            }.getOrDefault(emptyList())
            _uiState.update {
                if (!it.isCategoryCorrectionVisible || it.similarProductQuery != query) it
                else it.copy(similarProductResults = results, isSearchingSimilarProducts = false)
            }
        }
    }

    private fun saveUserProductCategory(product: CanonicalProduct, state: AddItemUiState) {
        val level3Id = state.categoryCorrectionLevel3Id
        if (level3Id == null || resolveTaxonomyPath(level3Id, state.taxonomy).first == null) {
            _uiState.update { it.copy(categoryCorrectionError = "Seleziona una categoria valida") }
            return
        }
        val currentId = state.correctedLevel3Id ?: state.assignedLevel3Id ?: product.level3Id
        if (level3Id == currentId) {
            _uiState.update { it.copy(categoryCorrectionError = "Seleziona una categoria diversa da quella attuale") }
            return
        }
        _uiState.update { it.copy(isSavingCategoryRule = true, categoryCorrectionError = null) }
        viewModelScope.launch {
            try {
                val (l1, l2, _) = resolveTaxonomyPath(level3Id, state.taxonomy)
                val level1 = state.taxonomy.filterIsInstance<TaxonomyLevel.Level1>().firstOrNull { it.id == l1 }
                val level2 = state.taxonomy.filterIsInstance<TaxonomyLevel.Level2>().firstOrNull { it.id == l2 }
                val level3 = state.taxonomy.filterIsInstance<TaxonomyLevel.Level3>().first { it.id == level3Id }
                val updated = product.copy(
                    level1Id = l1, level1Name = level1?.name,
                    level2Id = l2, level2Name = level2?.name,
                    level3Id = level3Id, level3Name = level3.name, compatibleUnits = emptyList(),
                )
                withContext(ioDispatcher) {
                    if (!catalogRepository.updateUserProduct(product.id, product.name, level3Id)) {
                        throw IllegalStateException("Impossibile aggiornare il prodotto")
                    }
                    editItem?.let {
                        shoppingRepository.update(it.copy(level3Id = level3Id, updatedAt = System.currentTimeMillis()))
                    }
                }
                val units = compatibleUnitsFor(updated)
                _uiState.update {
                    it.copy(
                        selectedProduct = updated,
                        compatibleUnits = units,
                        selectedUnit = it.selectedUnit?.takeIf { unit -> unit in units },
                        correctedLevel3Id = level3Id,
                        correctedCategoryPath = categoryPathFor(level3Id, state.taxonomy),
                        assignedLevel3Id = null,
                        isCategoryCorrectionVisible = false,
                        isSavingCategoryRule = false,
                        categoryCorrectionMessage = "Categoria aggiornata",
                    )
                }
            } catch (e: CancellationException) {
                _uiState.update { it.copy(isSavingCategoryRule = false) }
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(isSavingCategoryRule = false,
                        categoryCorrectionError = e.message ?: "Errore durante l'aggiornamento")
                }
            }
        }
    }

    private fun handleApplyCategoryCorrection() {
        val state = _uiState.value
        if (state.isSavingCategoryRule) return
        val product = state.selectedProduct ?: return
        if (isEditMode && product.isUserDefined) {
            saveUserProductCategory(product, state)
            return
        }
        val useCase = correctCategoryUseCase
        if (useCase == null) {
            _uiState.update {
                it.copy(categoryCorrectionError = "Correzione categoria non disponibile")
            }
            return
        }
        val newLevel3Id = state.categoryCorrectionLevel3Id
        if (newLevel3Id == null) {
            _uiState.update {
                it.copy(categoryCorrectionError = "Seleziona una categoria")
            }
            return
        }
        val expression = state.categoryCorrectionExpression.trim().ifBlank { product.name }
        val currentLevel3Id = state.correctedLevel3Id ?: state.assignedLevel3Id ?: product.level3Id

        val assignment = CategoryAssignment(
            suggestedLevel3Id = currentLevel3Id,
            confidence = 1.0,
            source = AssignmentSource.DEFAULT,
            product = product,
            userExpression = expression,
        )

        _uiState.update {
            it.copy(isSavingCategoryRule = true, categoryCorrectionError = null)
        }
        viewModelScope.launch {
            try {
                val correction = useCase(assignment, newLevel3Id)
                if (!correction.isEffective) {
                    _uiState.update {
                        it.copy(
                            isSavingCategoryRule = false,
                            categoryCorrectionError =
                                "Seleziona una categoria diversa da quella attuale",
                        )
                    }
                    return@launch
                }
                val canRemember = useCase.canShowRememberPrompt(assignment, correction)
                _uiState.update {
                    it.copy(
                        isCategoryCorrectionVisible = false,
                        isSavingCategoryRule = false,
                        pendingCategoryCorrection = if (canRemember) correction else null,
                        pendingCategoryAssignment = if (canRemember) assignment else null,
                        correctedCategoryPath = categoryPathFor(
                            newLevel3Id,
                            state.taxonomy,
                        ),
                        correctedLevel3Id = newLevel3Id,
                        categoryCorrectionMessage = if (canRemember) {
                            null
                        } else {
                            "Nessuna regola salvata"
                        },
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isSavingCategoryRule = false,
                        categoryCorrectionError =
                            e.message ?: "Errore durante la correzione della categoria",
                    )
                }
            }
        }
    }

    private fun handleConfirmRememberCategory() {
        val state = _uiState.value
        if (state.isSavingCategoryRule) return
        val correction = state.pendingCategoryCorrection ?: return
        val assignment = state.pendingCategoryAssignment ?: return
        val useCase = correctCategoryUseCase
        if (useCase == null) {
            _uiState.update {
                it.copy(categoryCorrectionMessage = "Correzione categoria non disponibile")
            }
            return
        }

        _uiState.update { it.copy(isSavingCategoryRule = true) }
        viewModelScope.launch {
            try {
                useCase.confirmRemember(assignment, correction)
                _uiState.update {
                    it.copy(
                        isSavingCategoryRule = false,
                        pendingCategoryCorrection = null,
                        pendingCategoryAssignment = null,
                        categoryCorrectionMessage = "Regola appresa salvata",
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isSavingCategoryRule = false,
                        pendingCategoryCorrection = null,
                        pendingCategoryAssignment = null,
                        categoryCorrectionMessage =
                            "Errore durante il salvataggio della regola",
                    )
                }
            }
        }
    }

    private fun handleDismissRememberCategory() {
        if (_uiState.value.isSavingCategoryRule) return
        correctCategoryUseCase?.declineRemember()
        _uiState.update {
            it.copy(
                isSavingCategoryRule = false,
                pendingCategoryCorrection = null,
                pendingCategoryAssignment = null,
                categoryCorrectionMessage = "Nessuna regola salvata",
            )
        }
    }

    /** Percorso L1 > L2 > L3 della categoria, con fallback leggibile. */
    private fun categoryPathFor(
        level3Id: Long,
        taxonomy: List<TaxonomyLevel>,
    ): String {
        val level3 = taxonomy
            .filterIsInstance<TaxonomyLevel.Level3>()
            .firstOrNull { it.id == level3Id }
            ?: return "Categoria #$level3Id"
        val level2 = taxonomy
            .filterIsInstance<TaxonomyLevel.Level2>()
            .firstOrNull { it.id == level3.level2Id }
        val level1 = level2?.let { selected ->
            taxonomy.filterIsInstance<TaxonomyLevel.Level1>()
                .firstOrNull { it.id == selected.level1Id }
        }
        return listOfNotNull(level1?.name, level2?.name, level3.name)
            .joinToString(" > ")
    }

    private fun handleQuantityChanged(quantityText: String) {
        val parsed = parseQuantityText(quantityText)
        val hasValidQuantity = parsed != null && parsed > 0
        _uiState.update {
            it.copy(
                // Conserva il testo così com'è: l'utente può svuotare il campo.
                // La validazione avviene su "Avanti"/"Aggiungi".
                quantityText = quantityText,
                // Dopo un azzeramento, digitare una quantità ripristina l'unità
                // predefinita del prodotto: la quantità non resta senza unità.
                selectedUnit = if (hasValidQuantity && it.selectedUnit == null) {
                    it.compatibleUnits.firstOrNull()
                } else {
                    it.selectedUnit
                },
                errors = it.errors.minus("quantity"),
            )
        }
    }

    /** Azzera entrambi i campi opzionali della pagina quantità. */
    private fun handleClearQuantityAndUnit() {
        _uiState.update {
            it.copy(
                quantityText = "",
                selectedUnit = null,
                errors = it.errors.minus("quantity").minus("unit"),
            )
        }
    }

    private fun handleUnitChanged(unit: StandardUnit) {
        _uiState.update {
            it.copy(selectedUnit = unit, errors = it.errors.minus("unit"))
        }
    }

    private fun handleBrandChanged(brand: String) {
        _uiState.update { it.copy(brand = brand) }
    }

    private fun handleVariantChanged(variant: String) {
        _uiState.update { it.copy(variant = variant) }
    }

    private fun handleConditionChanged(condition: String) {
        _uiState.update { it.copy(condition = condition) }
    }

    private fun handleNextStep() {
        _uiState.update { state ->
            // Valida prima di avanzare: quantità vuota è ammessa, mentre un
            // valore non numerico o <= 0 resta sullo step corrente.
            val errors = validateStep(state.currentStep, state)
            val nextStep = when (state.currentStep) {
                1 -> if (errors.isEmpty() && state.canProceedToStep2) 2 else 1
                2 -> if (errors.isEmpty()) 3 else 2
                3 -> 4
                else -> state.currentStep
            }
            state.copy(currentStep = nextStep, errors = errors)
        }
    }

    private fun handlePreviousStep() {
        // Con il form "Nuovo prodotto" aperto, "Indietro" chiude il form
        // senza cambiare step (Story 7.1).
        if (_uiState.value.isNewProductFormVisible) {
            handleHideNewProductForm()
            return
        }
        _uiState.update { state ->
            // In edit mode, non permettere di tornare allo step 1 (ricerca)
            val minStep = if (isEditMode) 2 else 1
            state.copy(currentStep = maxOf(minStep, state.currentStep - 1))
        }
    }

    private fun handleConfirm() {
        val state = _uiState.value
        if (state.isSaving) return
        // Valida sempre step 4 (conferma) indipendentemente da currentStep
        val errors = validateStep(4, state)
        if (errors.isNotEmpty()) {
            _uiState.update { it.copy(errors = errors, currentStep = 4) }
            return
        }

        val product = state.selectedProduct ?: return
        // La quantità è opzionale: 0.0 è il valore sentinella che la UI
        // interpreta come "non specificata". L'unità resta valorizzata per
        // rispettare il modello dati, ma non viene mostrata in lista.
        val quantity = if (state.hasQuantity) state.quantity else 0.0
        val unit = state.selectedUnit
            ?: state.compatibleUnits.firstOrNull()
            ?: StandardUnit.PIECE

        // Marca e variante si salvano sempre in forma "capitalized": "barilla"
        // e "BARILLA" diventano "Barilla", così non nascono duplicati.
        val brand = ProductNameNormalizer.capitalizeFirstWord(state.brand).ifBlank { null }
        val variant = ProductNameNormalizer.capitalizeFirstWord(state.variant).ifBlank { null }
        val condition = state.condition.ifBlank { null }
        val resolvedLevel3Id = state.correctedLevel3Id ?: state.assignedLevel3Id

        _uiState.update { it.copy(isSaving = true, errors = it.errors.minus("confirm")) }

        if (isEditMode) {
            val item = editItem!!.copy(
                productId = product.id,
                quantity = quantity,
                unit = unit,
                brand = brand,
                variant = variant,
                condition = condition,
                isChecked = editItem!!.isChecked, // mantiene stato check
                updatedAt = System.currentTimeMillis(),
                productName = product.name,
                level3Id = resolvedLevel3Id ?: editItem.level3Id,
            )
            viewModelScope.launch {
                try {
                    withContext(ioDispatcher) {
                        shoppingRepository.update(item)
                        rememberAttributesBestEffort(brand, variant)
                    }
                    handleReset()
                    _saved.emit(Unit)
                } catch (e: CancellationException) {
                    _uiState.update { it.copy(isSaving = false) }
                    throw e
                } catch (e: Exception) {
                    _uiState.update {
                        it.copy(
                            isSaving = false,
                            errors = it.errors + ("confirm" to (e.message ?: "Errore durante il salvataggio")),
                        )
                    }
                }
            }
            return
        }

        val draft = VoiceItemDraft(
            product = product,
            quantity = quantity,
            unit = unit,
            brand = brand,
            variant = variant,
            condition = condition,
            spokenExpression = selectionExpression ?: product.name,
            overrideLevel3Id = resolvedLevel3Id,
        )

        viewModelScope.launch {
            try {
                val existing = withContext(ioDispatcher) {
                    val matchingItems = shoppingRepository.getAllItems().first().filter {
                        it.id.isNotBlank() && it.productId == product.id &&
                            (it.level3Id ?: product.level3Id) == (resolvedLevel3Id ?: product.level3Id) &&
                            duplicateAttributeCompatible(it.brand, draft.brand) &&
                            duplicateAttributeCompatible(it.variant, draft.variant) &&
                            duplicateAttributeCompatible(it.condition, draft.condition)
                    }
                    // Più righe possibili non autorizzano a modificarne una arbitrariamente.
                    matchingItems.singleOrNull()
                }
                if (existing != null) {
                    val canSum = resolveDuplicateUseCase.canSum(existing, draft.quantity, draft.unit, draft.brand, draft.variant, draft.condition)
                    _uiState.update {
                        it.copy(
                            isSaving = false,
                            duplicatePrompt = ManualDuplicatePrompt(
                                existingItem = existing,
                                draft = draft,
                                canSum = canSum,
                            ),
                        )
                    }
                    return@launch
                }

                val item = ShoppingItem(
                    id = UUID.randomUUID().toString(),
                    productId = product.id,
                    quantity = quantity,
                    unit = unit,
                    brand = brand,
                    variant = variant,
                    condition = condition,
                    isChecked = false,
                    createdAt = System.currentTimeMillis(),
                    updatedAt = System.currentTimeMillis(),
                    productName = product.name,
                    level3Id = resolvedLevel3Id,
                )
                withContext(ioDispatcher) {
                    shoppingRepository.insert(item)
                    rememberAttributesBestEffort(brand, variant)
                }
                handleReset()
                _saved.emit(Unit)
            } catch (e: CancellationException) {
                _uiState.update { it.copy(isSaving = false) }
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        errors = it.errors + ("confirm" to (e.message ?: "Errore durante il salvataggio")),
                    )
                }
            }
        }
    }

    private suspend fun rememberAttributesBestEffort(brand: String?, variant: String?) {
        try {
            userAttributeRepository?.remember(UserAttributeType.BRAND, brand.orEmpty())
            userAttributeRepository?.remember(UserAttributeType.VARIANT, variant.orEmpty())
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // I suggerimenti restano quelli già noti.
        }
    }

    private fun handleResolveDuplicate(option: ResolutionOption) {
        val prompt = _uiState.value.duplicatePrompt ?: return
        if (option == ResolutionOption.CANCEL) {
            _uiState.update { it.copy(duplicatePrompt = null) }
            return
        }
        if (_uiState.value.isSaving) return

        _uiState.update { it.copy(isSaving = true, errors = it.errors.minus("confirm")) }
        viewModelScope.launch {
            try {
                val result = withContext(ioDispatcher) {
                    resolveDuplicateUseCase.resolveDuplicate(
                        existing = prompt.existingItem,
                        draft = prompt.draft,
                        option = option,
                    )
                }
                if (result.action == DuplicateOutcomeAction.INCOMPATIBLE_SUM) {
                    _uiState.update {
                        it.copy(
                            isSaving = false,
                            duplicatePrompt = null,
                            errors = it.errors + ("confirm" to "Unità incompatibili per la somma"),
                        )
                    }
                    return@launch
                }
                handleReset()
                _saved.emit(Unit)
            } catch (e: CancellationException) {
                _uiState.update { it.copy(isSaving = false) }
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        errors = it.errors + ("confirm" to (e.message ?: "Errore durante il salvataggio")),
                    )
                }
            }
        }
    }

    private fun handleDismissDuplicateResolution() {
        _uiState.update { it.copy(duplicatePrompt = null) }
    }

    private fun handleCancel() {
        handleReset()
    }

    private fun handleReset() {
        cancelNewProductJobs()
        hasUserToggledCategoryEditor = false
        if (isEditMode) {
            // In edit mode, reset to original values or clear
            initializeEditMode()
        } else {
            _uiState.update {
                AddItemUiState(
                    isEditMode = false,
                    taxonomy = it.taxonomy,
                    brandSuggestions = it.brandSuggestions,
                    variantSuggestions = it.variantSuggestions,
                )
            }
        }
    }

    /** Validazione per step corrente */
    private fun validateStep(step: Int, state: AddItemUiState): Map<String, String> {
        val errors = mutableMapOf<String, String>()
        when (step) {
            1 -> {
                if (!state.canProceedToStep2) errors["product"] = "Seleziona un prodotto"
            }
            2 -> {
                // Quantità e unità sono opzionali: si valida solo una quantità
                // effettivamente compilata.
                quantityValidationError(state)?.let { errors["quantity"] = it }
            }
            3 -> {} // Attributi opzionali
            4 -> {
                if (!state.isValidForConfirm) {
                    if (!state.canProceedToStep2) errors["product"] = "Seleziona un prodotto"
                    quantityValidationError(state)?.let { errors["quantity"] = it }
                }
            }
        }
        return errors
    }

    /**
     * Messaggio di errore per il campo quantità, o null se valido.
     * Il campo vuoto è valido: quantità e unità non sono obbligatorie.
     */
    private fun quantityValidationError(state: AddItemUiState): String? = when {
        state.quantityText.isBlank() -> null
        parseQuantityText(state.quantityText) == null -> "Inserisci una quantità valida"
        state.quantity <= 0 -> "La quantità deve essere maggiore di zero"
        else -> null
    }

    /** Factory per modalità INSERT */
    companion object {
        private const val SUGGESTION_DEBOUNCE_MS = 220L

        fun forInsert(
            catalogRepository: CatalogRepository,
            shoppingRepository: ShoppingListRepository,
            createProductUseCase: CreateCanonicalProductUseCase,
            createLevel3UseCase: CreateUserLevel3UseCase,
            correctCategoryUseCase: CorrectCategoryUseCase? = null,
            categorySuggestionEngine: CategorySuggestionEngine? = null,
        ): AddItemViewModel = AddItemViewModel(
            catalogRepository = catalogRepository,
            shoppingRepository = shoppingRepository,
            createProductUseCase = createProductUseCase,
            createLevel3UseCase = createLevel3UseCase,
            correctCategoryUseCase = correctCategoryUseCase,
            categorySuggestionEngine = categorySuggestionEngine,
        )

        /** Factory per modalità EDIT */
        fun forEdit(
            catalogRepository: CatalogRepository,
            shoppingRepository: ShoppingListRepository,
            createProductUseCase: CreateCanonicalProductUseCase,
            createLevel3UseCase: CreateUserLevel3UseCase,
            item: ShoppingItem,
            correctCategoryUseCase: CorrectCategoryUseCase? = null,
            categorySuggestionEngine: CategorySuggestionEngine? = null,
        ): AddItemViewModel = AddItemViewModel(
            catalogRepository = catalogRepository,
            shoppingRepository = shoppingRepository,
            createProductUseCase = createProductUseCase,
            createLevel3UseCase = createLevel3UseCase,
            correctCategoryUseCase = correctCategoryUseCase,
            editItem = item,
            categorySuggestionEngine = categorySuggestionEngine,
        )
    }
}

/**
 * Valori del comando vocale applicati alla prima selezione del prodotto.
 *
 * @property quantityText quantità già formattata per il campo testo
 * @property unit unità richiesta, se compatibile con il prodotto
 * @property variant variante da precompilare (già capitalizzata dal parser)
 */
private data class VoicePrefill(
    val quantityText: String,
    val unit: StandardUnit?,
    val variant: String,
    val brand: String = "",
    val condition: String = "",
)

private fun sortProductsByRelevance(
    products: List<CanonicalProduct>,
    rawQuery: String,
): List<CanonicalProduct> {
    val normalizedQuery = ProductNameNormalizer.normalize(rawQuery)
    if (normalizedQuery.isBlank() || products.size <= 1) return products
    return products.sortedWith(
        compareBy<CanonicalProduct>(
            { product ->
                val normalizedName = ProductNameNormalizer.normalize(product.name)
                when {
                    normalizedName == normalizedQuery -> 0
                    normalizedName.startsWith(normalizedQuery) -> 1
                    else -> 2
                }
            },
            { product -> ProductNameNormalizer.normalize(product.name) },
        ),
    )
}
