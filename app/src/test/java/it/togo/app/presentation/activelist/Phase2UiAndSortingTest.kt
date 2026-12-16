package it.togo.app.presentation.activelist

import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import it.togo.app.domain.model.ActionItem
import it.togo.app.domain.model.CanonicalProduct
import it.togo.app.domain.model.ShoppingItem
import it.togo.app.domain.model.StandardUnit
import it.togo.app.domain.model.TaxonomyLevel
import it.togo.app.domain.repository.CatalogRepository
import it.togo.app.domain.repository.ShoppingListRepository
import it.togo.app.domain.usecase.ShareListUseCase
import it.togo.app.ui.theme.TogoTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class Phase2UiAndSortingTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Before
    fun setup() {
        stopKoin()
    }

    @Test
    fun `actionSheet in modifica mostra Salva mentre aggiunta mostra titolo chiaro e azzera errore`() {
        var cleared = false
        val editing = ActionItem(id = "a1", text = "Pagare bolletta")

        composeRule.setContent {
            TogoTheme(darkTheme = false) {
                ActionSheet(
                    onDismiss = {},
                    editingAction = editing,
                    errorMessage = "Azione già presente",
                    onClearError = { cleared = true },
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Modifica cosa da fare").assertIsDisplayed()
        composeRule.onNodeWithText("Salva").assertIsDisplayed()

        composeRule.onNode(hasSetTextAction()).performTextInput(" luce")
        composeRule.waitForIdle()
        assertTrue(cleared)
    }

    @Test
    fun `actionSheet in creazione mostra Aggiungi cosa da fare e placeholder`() {
        composeRule.setContent {
            TogoTheme(darkTheme = false) {
                ActionSheet(onDismiss = {})
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Aggiungi cosa da fare").assertIsDisplayed()
        composeRule.onNode(hasSetTextAction())
            .performSemanticsAction(SemanticsActions.RequestFocus)
        composeRule.mainClock.advanceTimeBy(500L)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Es. Chiamare il dentista", useUnmergedTree = true)
            .assertExists()
        composeRule.onNodeWithText("Aggiungi").assertIsDisplayed()
    }

    @Test
    fun `activeListViewModel e ShareListUseCase ordinano voci nello stesso L3 alfabeticamente per nome`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val taxonomy = listOf(
                TaxonomyLevel.Level1(id = 1L, name = "Ortofrutta", sortOrder = 1),
                TaxonomyLevel.Level2(id = 10L, name = "Verdura", sortOrder = 1, level1Id = 1L),
                TaxonomyLevel.Level3(id = 100L, name = "Freschi", sortOrder = 1, level2Id = 10L),
            )
            // productId in ordine inverso rispetto all'alfabeto
            val products = listOf(
                CanonicalProduct(id = 10L, name = "Zucchine", level3Id = 100L),
                CanonicalProduct(id = 20L, name = "Carote", level3Id = 100L),
                CanonicalProduct(id = 30L, name = "Avocado", level3Id = 100L),
            )
            val items = listOf(
                ShoppingItem(id = "i1", productId = 10L, quantity = 1.0, unit = StandardUnit.KILOGRAM, level3Id = 100L),
                ShoppingItem(id = "i2", productId = 20L, quantity = 1.0, unit = StandardUnit.KILOGRAM, level3Id = 100L),
                ShoppingItem(id = "i3", productId = 30L, quantity = 1.0, unit = StandardUnit.PIECE, level3Id = 100L),
            )

            val catalogRepo = object : CatalogRepository {
                override fun search(query: String): Flow<List<CanonicalProduct>> = flowOf(emptyList())
                override suspend fun getById(id: Long): CanonicalProduct? = products.firstOrNull { it.id == id }
                override fun getTaxonomy(): Flow<List<TaxonomyLevel>> = flowOf(taxonomy)
            }
            val shoppingRepo = object : ShoppingListRepository {
                override fun getAllItems(): Flow<List<ShoppingItem>> = flowOf(items)
                override fun getActiveItems(): Flow<List<ShoppingItem>> = flowOf(items)
                override fun getCheckedItems(): Flow<List<ShoppingItem>> = flowOf(emptyList())
                override suspend fun insert(item: ShoppingItem) = Unit
                override suspend fun update(item: ShoppingItem) = Unit
                override suspend fun delete(itemId: String) = Unit
                override suspend fun getByProductId(productId: Long): ShoppingItem? = null
                override suspend fun checkout(checkedItemIds: List<String>): Boolean = true
            }

            val vm = ActiveListViewModel(shoppingRepo, catalogRepo)
            val state = vm.uiState.first { it.activeGroups.isNotEmpty() }

            val orderedIds = state.activeGroups
                .single()
                .level2Groups
                .single()
                .level3Groups
                .single()
                .items
                .map { it.productId }
            assertEquals(listOf(30L, 20L, 10L), orderedIds)

            val shareText = ShareListUseCase(shoppingRepo, catalogRepo)()?.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
            val sharedLines = shareText.lines().filter { it.startsWith("  ") }.map { it.trim() }
            assertEquals(listOf("Avocado 1 pz", "Carote 1 kg", "Zucchine 1 kg"), sharedLines)
        } finally {
            Dispatchers.resetMain()
        }
    }
}
