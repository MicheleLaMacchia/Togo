package it.togo.app.presentation.rules

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import it.togo.app.domain.model.CanonicalProduct
import it.togo.app.domain.model.LearnedRule
import it.togo.app.domain.model.TaxonomyLevel
import it.togo.app.domain.catalog.ProductNameNormalizer
import it.togo.app.domain.repository.CatalogRepository
import it.togo.app.domain.repository.LearnedRulesRepository
import it.togo.app.domain.usecase.LearnedRuleManager
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers

/**
 * ViewModel MVI per la schermata Gestione Regole Apprese.
 *
 * Espone regole (filtrate da orfane), gestisce ricerca, CRUD completo.
 */
class LearnedRulesViewModel(
    private val learnedRuleManager: LearnedRuleManager,
    private val catalogRepository: CatalogRepository,
    private val learnedRulesRepository: LearnedRulesRepository,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {

    private val _searchQuery = MutableStateFlow("")
    /** Esposta direttamente per evitare desincronizzazione del cursore durante la digitazione. */
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _snackbarState = MutableStateFlow<Pair<Long, String?>>(0L to null)
    private var nextSnackbarId = 1L
    private val _isDeleteDialogOpen = MutableStateFlow(false)
    private val _ruleToDelete = MutableStateFlow<LearnedRule?>(null)
    private val _editingRule = MutableStateFlow<LearnedRule?>(null)

    private val _uiState = MutableStateFlow(LearnedRulesUiState())
    val uiState: StateFlow<LearnedRulesUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch(ioDispatcher) {
            // Se la tassonomia non è disponibile la schermata resta usabile:
            // mostra i fallback con gli ID invece di non emettere alcuno stato.
            val taxonomyFlow = try {
                catalogRepository.getTaxonomy()
                    .catch { emit(emptyList<TaxonomyLevel>()) }
            } catch (_: Exception) {
                flowOf(emptyList<TaxonomyLevel>())
            }

            // Risoluzione nomi prodotto e categoria eseguita SOLO quando cambiano regole
            // o tassonomia, mai ad ogni carattere digitato dall'utente nella ricerca.
            val resolvedCatalogFlow = combine(
                learnedRulesRepository.getAll(),
                taxonomyFlow,
            ) { rules, taxonomy ->
                resolveCatalogSnapshot(rules, taxonomy)
            }.distinctUntilChanged()

            val dialogState = combine(
                _isDeleteDialogOpen,
                _ruleToDelete,
                _editingRule,
            ) { dialogOpen, deleteRule, editingRule -> Triple(dialogOpen, deleteRule, editingRule) }

            combine(
                resolvedCatalogFlow,
                _searchQuery,
                _snackbarState,
                dialogState,
            ) { snapshot, rawQuery, (snackbarId, snackbar), (dialogOpen, deleteRule, editingRule) ->
                val normalizedQuery = ProductNameNormalizer.normalize(rawQuery)
                val filtered = if (normalizedQuery.isEmpty()) {
                    snapshot.validRules
                } else {
                    snapshot.validRules.filter { rule ->
                        val productName = snapshot.productNames[rule.productId].orEmpty()
                        val categoryName = snapshot.categoryNames[rule.id].orEmpty()
                        val categoryPath = snapshot.categoryPaths[rule.id].orEmpty()
                        ProductNameNormalizer.normalize(rule.userExpression).contains(normalizedQuery) ||
                            ProductNameNormalizer.normalize(productName).contains(normalizedQuery) ||
                            ProductNameNormalizer.normalize(categoryName).contains(normalizedQuery) ||
                            ProductNameNormalizer.normalize(categoryPath).contains(normalizedQuery)
                    }
                }

                LearnedRulesUiState(
                    rules = snapshot.validRules,
                    filteredRules = filtered,
                    searchQuery = rawQuery,
                    isEmpty = filtered.isEmpty(),
                    isDeleteDialogOpen = dialogOpen,
                    ruleToDelete = deleteRule,
                    editingRule = editingRule,
                    snackbarMessage = snackbar,
                    snackbarId = snackbarId,
                    productNames = snapshot.productNames,
                    categoryNames = snapshot.categoryNames,
                    categoryPaths = snapshot.categoryPaths,
                    categoryOptions = snapshot.categoryOptions,
                )
            }.distinctUntilChanged().collect { state ->
                _uiState.value = state
            }
        }
    }

    private suspend fun resolveCatalogSnapshot(
        rules: List<LearnedRule>,
        taxonomy: List<TaxonomyLevel>,
    ): ResolvedCatalogSnapshot {
        val level1ById = taxonomy
            .filterIsInstance<TaxonomyLevel.Level1>()
            .associateBy { it.id }
        val level2ById = taxonomy
            .filterIsInstance<TaxonomyLevel.Level2>()
            .associateBy { it.id }
        val level3ById = taxonomy
            .filterIsInstance<TaxonomyLevel.Level3>()
            .associateBy { it.id }

        val categoryOptions = level3ById.values
            .sortedBy { level3 ->
                val level2 = level2ById[level3.level2Id]
                val level1 = level2?.let { level1ById[it.level1Id] }
                ProductNameNormalizer.normalize(
                    listOfNotNull(
                        level1?.name,
                        level2?.name,
                        level3.name,
                    ).joinToString(" "),
                )
            }
            .map { level3 ->
                val level2 = level2ById[level3.level2Id]
                val level1 = level2?.let { level1ById[it.level1Id] }
                CategoryOption(
                    id = level3.id,
                    label = listOfNotNull(level1?.name, level2?.name, level3.name)
                        .joinToString(" > "),
                )
            }

        val productNames = mutableMapOf<Long, String>()
        val categoryNames = mutableMapOf<String, String>()
        val categoryPaths = mutableMapOf<String, String>()
        val products = mutableMapOf<Long, CanonicalProduct?>()
        val validRules = mutableListOf<LearnedRule>()

        for (rule in rules) {
            val product = if (products.containsKey(rule.productId)) {
                products[rule.productId]
            } else {
                catalogRepository.getById(rule.productId).also {
                    products[rule.productId] = it
                }
            } ?: continue

            validRules += rule
            productNames[rule.productId] = product.name

            val level3 = level3ById[rule.level3Id]
            val level2 = level3?.let { level2ById[it.level2Id] }
            val level1 = level2?.let { level1ById[it.level1Id] }
            val useProductNames = level3 == null && rule.level3Id == product.level3Id
            categoryNames[rule.id] = level3?.name
                ?: product.level3Name.takeIf { useProductNames }
                ?: "#${rule.level3Id}"
            categoryPaths[rule.id] = if (useProductNames) {
                listOfNotNull(
                    product.level1Name,
                    product.level2Name,
                    product.level3Name,
                ).joinToString(" > ").ifBlank { categoryNames.getValue(rule.id) }
            } else {
                listOfNotNull(level1?.name, level2?.name, level3?.name)
                    .joinToString(" > ")
                    .ifBlank { categoryNames.getValue(rule.id) }
            }
        }

        return ResolvedCatalogSnapshot(
            validRules = validRules,
            productNames = productNames,
            categoryNames = categoryNames,
            categoryPaths = categoryPaths,
            categoryOptions = categoryOptions,
        )
    }

    fun onSearchQueryChange(query: String) {
        _searchQuery.value = query
    }

    fun deactivateRule(rule: LearnedRule) {
        viewModelScope.launch {
            try {
                learnedRuleManager.deactivate(rule.id)
                showSnackbar("Regola disattivata")
            } catch (e: Exception) {
                showSnackbar("Errore durante la disattivazione")
            }
        }
    }

    fun reactivateRule(rule: LearnedRule) {
        viewModelScope.launch {
            try {
                learnedRuleManager.reactivate(rule.id)
                showSnackbar("Regola riattivata")
            } catch (e: Exception) {
                showSnackbar("Errore durante la riattivazione")
            }
        }
    }

    /**
     * Avvia la modifica della categoria di una regola.
     */
    fun startEditCategory(rule: LearnedRule) {
        _editingRule.value = rule
    }

    /**
     * Conferma la modifica della categoria con nuovo level3Id.
     */
    fun updateCategory(newLevel3Id: Long) {
        viewModelScope.launch {
            try {
                _editingRule.value?.let { rule ->
                    learnedRuleManager.update(rule.id, level3Id = newLevel3Id)
                    showSnackbar("Categoria aggiornata")
                }
            } catch (e: Exception) {
                showSnackbar("Errore durante l'aggiornamento")
            }
            _editingRule.value = null
        }
    }

    fun cancelEdit() {
        _editingRule.value = null
    }

    fun requestDelete(rule: LearnedRule) {
        _ruleToDelete.value = rule
        _isDeleteDialogOpen.value = true
    }

    fun confirmDelete() {
        viewModelScope.launch {
            try {
                _ruleToDelete.value?.let { rule ->
                    learnedRuleManager.delete(rule.id)
                    showSnackbar("Regola eliminata")
                }
            } catch (e: Exception) {
                showSnackbar("Errore durante l'eliminazione")
            }
            _isDeleteDialogOpen.value = false
            _ruleToDelete.value = null
        }
    }

    fun cancelDelete() {
        _isDeleteDialogOpen.value = false
        _ruleToDelete.value = null
    }

    fun clearSnackbar() {
        _snackbarState.value = _snackbarState.value.first to null
    }

    private fun showSnackbar(message: String) {
        _snackbarState.value = (nextSnackbarId++) to message
    }

    private data class ResolvedCatalogSnapshot(
        val validRules: List<LearnedRule>,
        val productNames: Map<Long, String>,
        val categoryNames: Map<String, String>,
        val categoryPaths: Map<String, String>,
        val categoryOptions: List<CategoryOption>,
    )
}
