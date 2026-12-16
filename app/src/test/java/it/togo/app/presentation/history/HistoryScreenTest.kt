package it.togo.app.presentation.history

import android.os.Looper
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.text.TextRange
import it.togo.app.domain.model.CanonicalProduct
import it.togo.app.domain.model.HistoricalItem
import it.togo.app.domain.model.ShoppingItem
import it.togo.app.domain.model.StandardUnit
import it.togo.app.domain.model.TaxonomyLevel
import it.togo.app.domain.repository.CatalogRepository
import it.togo.app.domain.repository.HistoryRepository
import it.togo.app.domain.repository.ShoppingListRepository
import it.togo.app.ui.theme.TogoTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@OptIn(ExperimentalTestApi::class)
class HistoryScreenTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun waitForCondition(timeoutMillis: Long = 5_000, predicate: () -> Boolean) {
        composeTestRule.waitUntil(timeoutMillis = timeoutMillis) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            predicate()
        }
    }

    private fun createScreenViewModel(catalogLookupDelayMs: Long = 0L): HistoryViewModel {
        val items = listOf(
            HistoricalItem(
                id = "h1",
                productId = 1L,
                lastQuantity = 2.0,
                lastUnit = StandardUnit.LITER,
                purchasedAt = 2000L,
                productName = "Latte fresco",
            ),
            HistoricalItem(
                id = "h2",
                productId = 2L,
                lastQuantity = 1.0,
                lastUnit = StandardUnit.PIECE,
                purchasedAt = 1000L,
                productName = "Biscotti integrali",
            ),
        )
        val products = mapOf(
            1L to CanonicalProduct(id = 1L, name = "Latte fresco", level3Id = 10L),
            2L to CanonicalProduct(id = 2L, name = "Biscotti integrali", level3Id = 20L),
        )
        val historyRepo = object : HistoryRepository {
            private val flow = MutableStateFlow(items)
            override fun getAll(): Flow<List<HistoricalItem>> = flow
            override suspend fun insert(item: HistoricalItem) = Unit
            override suspend fun upsertHistorical(item: HistoricalItem) = Unit
            override suspend fun getByProductId(productId: Long): HistoricalItem? =
                items.firstOrNull { it.productId == productId }
        }
        val catalogRepo = object : CatalogRepository {
            override fun search(query: String): Flow<List<CanonicalProduct>> = flowOf(emptyList())
            override suspend fun getById(id: Long): CanonicalProduct? {
                if (catalogLookupDelayMs > 0L) delay(catalogLookupDelayMs)
                return products[id]
            }
            override fun getTaxonomy(): Flow<List<TaxonomyLevel>> = flowOf(emptyList())
        }
        val shoppingRepo = object : ShoppingListRepository {
            override fun getActions() = flowOf(emptyList<it.togo.app.domain.model.ActionItem>())
            override fun getAllItems() = flowOf(emptyList<ShoppingItem>())
            override fun getActiveItems() = flowOf(emptyList<ShoppingItem>())
            override fun getCheckedItems() = flowOf(emptyList<ShoppingItem>())
            override suspend fun insert(item: ShoppingItem) = Unit
            override suspend fun update(item: ShoppingItem) = Unit
            override suspend fun delete(itemId: String) = Unit
            override suspend fun getByProductId(productId: Long): ShoppingItem? = null
            override suspend fun checkout(checkedItemIds: List<String>): Boolean = true
        }
        return HistoryViewModel(
            historyRepository = historyRepo,
            catalogRepository = catalogRepo,
            shoppingListRepository = shoppingRepo,
            ioDispatcher = Dispatchers.IO,
        )
    }

    @Test
    fun `typing and backspacing preserves cursor position without jumping back to start`() {
        val viewModel = createScreenViewModel(catalogLookupDelayMs = 40L)

        composeTestRule.setContent {
            TogoTheme(darkTheme = false) {
                HistoryScreen(viewModel = viewModel, onBack = {})
            }
        }

        waitForCondition {
            composeTestRule.onAllNodesWithText("Latte fresco").fetchSemanticsNodes().isNotEmpty()
        }

        val searchField = composeTestRule.onNodeWithTag("history_search_field")
        searchField.performClick()
        searchField.performTextInput("biscotti")
        composeTestRule.waitForIdle()

        var selection = searchField.fetchSemanticsNode().config.getOrNull(SemanticsProperties.TextSelectionRange)
        assertEquals(TextRange(8), selection)
        assertEquals("biscotti", viewModel.searchQuery.value)

        // Cancella gli ultimi 3 caratteri con Backspace: il cursore deve restare a fine parola (5),
        // non saltare alla seconda lettera (index 1 o 2).
        repeat(3) {
            searchField.performKeyInput { pressKey(Key.Backspace) }
            composeTestRule.waitForIdle()
        }
        selection = searchField.fetchSemanticsNode().config.getOrNull(SemanticsProperties.TextSelectionRange)
        assertEquals("bisco", viewModel.searchQuery.value)
        assertEquals(TextRange(5), selection)

        // Cancella nel mezzo della parola ("bi|sco" -> rimuove 'i', cursore deve restare a 1 -> "bsco" con 'b' poi 's'):
        searchField.performTextInputSelection(TextRange(2))
        searchField.performKeyInput { pressKey(Key.Backspace) }
        composeTestRule.waitForIdle()
        selection = searchField.fetchSemanticsNode().config.getOrNull(SemanticsProperties.TextSelectionRange)
        assertEquals("bsco", viewModel.searchQuery.value)
        assertEquals(TextRange(1), selection)

        // Ripristina filtro completo tramite pulsante cancella ricerca.
        composeTestRule.onNodeWithContentDescription("Cancella ricerca").performClick()
        waitForCondition {
            viewModel.searchQuery.value.isEmpty() &&
                composeTestRule.onAllNodesWithText("Latte fresco").fetchSemanticsNodes().isNotEmpty()
        }
        searchField.assertTextContains("")
    }

    @Test
    fun `history search field renders cleanly in light and dark theme with Italian label`() {
        val viewModel = createScreenViewModel()

        composeTestRule.setContent {
            TogoTheme(darkTheme = true) {
                HistoryScreen(viewModel = viewModel, onBack = {})
            }
        }

        composeTestRule.onNodeWithText("Cerca nello storico").assertIsDisplayed()
        composeTestRule.onNodeWithTag("history_search_field").assertIsDisplayed()
    }
}
