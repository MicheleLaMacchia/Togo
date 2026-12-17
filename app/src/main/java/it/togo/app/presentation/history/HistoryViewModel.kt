package it.togo.app.presentation.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import it.togo.app.data.database.CatalogQueries
import it.togo.app.domain.model.CanonicalProduct
import it.togo.app.domain.model.HistoricalItem
import it.togo.app.domain.model.ShoppingItem
import it.togo.app.domain.repository.CatalogRepository
import it.togo.app.domain.repository.HistoryRepository
import it.togo.app.domain.repository.ShoppingListRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale

/** Confronto case-insensitive e tollerante agli spazi tra due attributi. */
private fun String?.sameTextAs(other: String?): Boolean =
    this?.trim()?.lowercase(Locale.ROOT) == other?.trim()?.lowercase(Locale.ROOT)

/**
 * ViewModel MVI per la schermata Storico.
 *
 * Espone storico prodotti, gestisce ricerca per nome e riaggiunta alla lista attiva.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HistoryViewModel(
    private val historyRepository: HistoryRepository,
    private val catalogRepository: CatalogRepository,
    private val shoppingListRepository: ShoppingListRepository,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {

    private val _searchQuery = MutableStateFlow("")
    /** Query corrente aggiornata in modo sincrono per evitare salti del cursore in Compose. */
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _snackbarMessage = MutableStateFlow<Pair<Long, String>?>(null)
    private var nextSnackbarId = 0L

    private val _uiState = MutableStateFlow(HistoryUiState())
    val uiState: StateFlow<HistoryUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch(ioDispatcher) {
            // I nomi prodotto dipendono solo dallo storico: risolverli qui evita
            // query al catalogo ad ogni pressione di tasto durante la ricerca.
            val resolvedHistory = historyRepository.getAll()
                .mapLatest { items ->
                    val productNames = mutableMapOf<Long, String>()
                    for (item in items) {
                        if (productNames.containsKey(item.productId)) continue
                        val name = catalogRepository.getById(item.productId)?.name ?: item.productName
                        if (name != null) {
                            productNames[item.productId] = name
                        }
                    }
                    items to productNames
                }

            combine(
                resolvedHistory,
                _searchQuery,
                _snackbarMessage
            ) { (items, productNames), query, snackbar ->
                val filtered = if (query.isBlank()) {
                    items
                } else {
                    filterItemsByName(items, query, productNames)
                }
                HistoryUiState(
                    items = items,
                    filteredItems = filtered,
                    productNames = productNames,
                    searchQuery = query,
                    isEmpty = filtered.isEmpty(),
                    snackbarMessage = snackbar?.second,
                    snackbarId = snackbar?.first ?: 0L,
                )
            }.distinctUntilChanged().collect { state ->
                _uiState.update {
                    // Preserva sempre la query sincrona più recente se è cambiata
                    // mentre combine stava completando sul dispatcher IO.
                    val latestQuery = _searchQuery.value
                    if (state.searchQuery == latestQuery) state else state.copy(searchQuery = latestQuery)
                }
            }
        }
    }

    /**
     * Aggiorna la query di ricerca in modo sincrono per la UI.
     */
    fun onSearchQueryChange(query: String) {
        _searchQuery.value = query
        _uiState.update { current ->
            if (current.searchQuery == query) current else current.copy(searchQuery = query)
        }
    }

    /**
     * Cerca prodotti nello storico per nome o attributi (case-insensitive,
     * accent-fold). Gli attributi sono marca, variante e conservazione.
     */
    private fun filterItemsByName(
        items: List<HistoricalItem>,
        query: String,
        productNames: Map<Long, String>,
    ): List<HistoricalItem> {
        val normalizedQuery = CatalogQueries.normalize(query).lowercase()
        return items.filter { item ->
            productNames[item.productId]?.let { name ->
                CatalogQueries.normalize(name).lowercase().contains(normalizedQuery)
            } == true ||
                listOfNotNull(item.brand, item.variant, item.condition).any { value ->
                    CatalogQueries.normalize(value).lowercase().contains(normalizedQuery)
                }
        }.sortedByDescending { it.purchasedAt }
    }

    /**
     * Riaggiunge un prodotto dallo storico alla lista attiva.
     */
    fun reAddToActiveList(item: HistoricalItem) {
        viewModelScope.launch(ioDispatcher) {
            // Verifica se la stessa variante è già presente nella lista attiva.
            // Il confronto ignora il case: "Coop" e "coop" sono la stessa voce.
            val activeItems = shoppingListRepository.getActiveItems().first()
            val alreadyExists = activeItems.any {
                it.productId == item.productId &&
                    !it.isChecked &&
                    it.brand.sameTextAs(item.brand) &&
                    it.variant.sameTextAs(item.variant) &&
                    it.condition.sameTextAs(item.condition)
            }

            if (alreadyExists) {
                showSnackbar("Già nella lista")
                return@launch
            }

            // Inserisce nuovo ShoppingItem con ultima quantità/unità e attributi
            // dallo storico: la voce riaggiunta resta riconoscibile.
            val productName = catalogRepository.getById(item.productId)?.name ?: item.productName
            shoppingListRepository.insert(
                ShoppingItem(
                    productId = item.productId,
                    quantity = item.lastQuantity,
                    unit = item.lastUnit,
                    brand = item.brand,
                    variant = item.variant,
                    condition = item.condition,
                    productName = productName,
                    level3Id = item.level3Id,
                )
            )
            showSnackbar("Aggiunto alla lista")
        }
    }

    /**
     * Mostra un messaggio snackbar.
     */
    fun showSnackbar(message: String) {
        _snackbarMessage.value = (++nextSnackbarId) to message
    }

    /**
     * Pulisce il messaggio snackbar.
     */
    fun clearSnackbar() {
        _snackbarMessage.value = null
    }
}
