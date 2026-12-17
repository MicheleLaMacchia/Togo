package it.togo.app.presentation.activelist

import it.togo.app.domain.model.ActionItem
import it.togo.app.domain.model.ActionScope
import it.togo.app.domain.model.ActionUrgency
import it.togo.app.domain.model.CanonicalProduct
import it.togo.app.domain.model.LearnedRule
import it.togo.app.domain.model.ShoppingItem
import it.togo.app.domain.model.StandardUnit
import it.togo.app.domain.model.TaxonomyLevel
import it.togo.app.domain.repository.CatalogRepository
import it.togo.app.domain.repository.LearnedRulesRepository
import it.togo.app.domain.repository.ShoppingListRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ActiveListCategoryAndUndoTest {

    private val testDispatcher = StandardTestDispatcher()

    private val taxonomy = listOf(
        TaxonomyLevel.Level1(id = 1L, name = "Ortofrutta", sortOrder = 1),
        TaxonomyLevel.Level1(id = 2L, name = "Bevande", sortOrder = 2),
        TaxonomyLevel.Level2(id = 10L, name = "Frutta fresca", sortOrder = 1, level1Id = 1L),
        TaxonomyLevel.Level2(id = 20L, name = "Acque", sortOrder = 1, level1Id = 2L),
        TaxonomyLevel.Level3(id = 100L, name = "Mele e pere", sortOrder = 1, level2Id = 10L),
        TaxonomyLevel.Level3(id = 200L, name = "Acqua naturale", sortOrder = 1, level2Id = 20L),
    )

    private val mela = CanonicalProduct(
        id = 1L,
        name = "Mela Golden",
        level3Id = 100L,
    )

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `override level3Id su ShoppingItem sposta la voce nel gruppo corretto`() = runTest(testDispatcher) {
        val item = ShoppingItem(
            id = "i1",
            productId = mela.id,
            quantity = 1.0,
            unit = StandardUnit.KILOGRAM,
            level3Id = 200L, // spostata in Bevande -> Acqua naturale
        )
        val repo = InMemoryShoppingRepo(listOf(item))
        val catalog = FakeCatalogRepo(mapOf(mela.id to mela), taxonomy)
        val vm = ActiveListViewModel(repo, catalog)

        val state = vm.uiState.first { it.activeGroups.isNotEmpty() }
        assertEquals(listOf("Bevande"), state.activeGroups.map { it.level1.name })
        assertEquals("Bevande, Acque, Acqua naturale", state.itemCategoryLabels["i1"])
    }

    @Test
    fun `regola appresa non sovrascrive una categoria non scelta per questa voce`() = runTest(testDispatcher) {
        val item = ShoppingItem(
            id = "i1",
            productId = mela.id,
            quantity = 1.0,
            unit = StandardUnit.KILOGRAM,
        )
        val repo = InMemoryShoppingRepo(listOf(item))
        val catalog = FakeCatalogRepo(mapOf(mela.id to mela), taxonomy)
        val rulesRepo = FakeLearnedRulesRepo(
            listOf(
                LearnedRule(
                    id = "r1",
                    userExpression = "mela",
                    productId = mela.id,
                    level3Id = 200L,
                    isActive = true,
                )
            )
        )
        val vm = ActiveListViewModel(repo, catalog, learnedRulesRepository = rulesRepo)

        val state = vm.uiState.first { it.activeGroups.isNotEmpty() }
        assertEquals(listOf("Ortofrutta"), state.activeGroups.map { it.level1.name })
    }

    @Test
    fun `prodotto utente eliminato ma con snapshot resta visibile in lista`() = runTest(testDispatcher) {
        val item = ShoppingItem(
            id = "orphan-with-snapshot",
            productId = 999L,
            quantity = 2.0,
            unit = StandardUnit.PIECE,
            productName = "Quinoa arcobaleno",
            level3Id = 100L,
        )
        val repo = InMemoryShoppingRepo(listOf(item))
        val catalog = FakeCatalogRepo(emptyMap(), taxonomy)
        val vm = ActiveListViewModel(repo, catalog)

        val state = vm.uiState.first { it.activeGroups.isNotEmpty() }
        assertEquals(1, state.activeCount)
        assertEquals("Ortofrutta", state.activeGroups.single().level1.name)
        assertEquals("Quinoa arcobaleno", state.productNames[999L])
    }

    @Test
    fun `DeleteItem espone itemDeleteUndoMessage con contatore e UndoDelete ripristina la voce`() =
        runTest(testDispatcher) {
            val item = ShoppingItem(
                id = "del-1",
                productId = mela.id,
                quantity = 1.0,
                unit = StandardUnit.KILOGRAM,
                productName = "Mela Golden",
                level3Id = 200L,
            )
            val repo = InMemoryShoppingRepo(listOf(item))
            val catalog = FakeCatalogRepo(mapOf(mela.id to mela), taxonomy)
            val vm = ActiveListViewModel(repo, catalog)
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                vm.uiState.collect {}
            }
            vm.uiState.first { it.activeCount == 1 }

            vm.onEvent(UiEvent.DeleteItem("del-1"))
            val afterDelete = vm.uiState.first {
                it.itemDeleteUndoMessage != null && it.activeCount == 0
            }
            assertEquals("Voce eliminata", afterDelete.itemDeleteUndoMessage)
            assertEquals(1, afterDelete.itemDeleteUndoCounter)
            assertEquals(0, afterDelete.activeCount)

            vm.onEvent(UiEvent.UndoDelete)
            val afterUndo = vm.uiState.first {
                it.activeCount == 1 && it.itemDeleteUndoMessage == null
            }
            assertEquals(1, afterUndo.activeCount)
            assertEquals("Bevande", afterUndo.activeGroups.single().level1.name)
            assertEquals(null, afterUndo.itemDeleteUndoMessage)
        }

    @Test
    fun `doppio tap check-off e uncheck immediato mantengono activeGroups coerente`() =
        runTest(testDispatcher) {
            val item = ShoppingItem(
                id = "chk-1",
                productId = mela.id,
                quantity = 1.0,
                unit = StandardUnit.KILOGRAM,
                productName = mela.name,
            )
            // Repository che NON aggiorna subito getAllItems per verificare lo stato ottimistico!
            val itemsFlow = MutableStateFlow(listOf(item))
            val repo = object : InMemoryShoppingRepo(listOf(item)) {
                override fun getAllItems(): Flow<List<ShoppingItem>> = itemsFlow
                override suspend fun update(item: ShoppingItem) = Unit
            }
            val catalog = FakeCatalogRepo(mapOf(mela.id to mela), taxonomy)
            val vm = ActiveListViewModel(repo, catalog)
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                vm.uiState.collect {}
            }
            vm.uiState.first { it.activeGroups.isNotEmpty() }

            vm.onEvent(UiEvent.CheckOff("chk-1", true))
            vm.onEvent(UiEvent.CheckOff("chk-1", true))
            advanceTimeBy(350)
            runCurrent()

            assertEquals(0, vm.uiState.value.activeCount)
            assertEquals(1, vm.uiState.value.checkedItems.size)
            assertTrue(vm.uiState.value.activeGroups.isEmpty())

            // Uncheck ottimistico senza aspettare Room: l'elemento deve subito rientrare in activeGroups!
            vm.onEvent(UiEvent.CheckOff("chk-1", false))
            runCurrent()

            assertEquals(1, vm.uiState.value.activeCount)
            assertTrue(vm.uiState.value.checkedItems.isEmpty())
            assertEquals(1, vm.uiState.value.activeGroups.size)
            assertEquals("chk-1", vm.uiState.value.activeGroups.single().items.single().id)
        }

    @Test
    fun `checkout pluralizza correttamente 1 voce vs piu voci e incrementa contatore`() =
        runTest(testDispatcher) {
            val item1 = ShoppingItem(id = "c1", productId = mela.id, quantity = 1.0, unit = StandardUnit.KILOGRAM, isChecked = true)
            val repo = InMemoryShoppingRepo(listOf(item1))
            val catalog = FakeCatalogRepo(mapOf(mela.id to mela), taxonomy)
            val vm = ActiveListViewModel(repo, catalog)
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                vm.uiState.collect {}
            }
            vm.uiState.first { it.checkedItems.size == 1 }

            vm.onEvent(UiEvent.Checkout)
            val deadline1 = System.currentTimeMillis() + 3_000
            while (vm.uiState.value.checkoutSnackbarCounter < 1 && System.currentTimeMillis() < deadline1) {
                runCurrent()
                Thread.sleep(10)
            }
            assertEquals("Spesa conclusa (1 voce)", vm.uiState.value.checkoutSnackbarMessage)
            assertEquals(1, vm.uiState.value.checkoutSnackbarCounter)

            val item2 = ShoppingItem(id = "c2", productId = mela.id, quantity = 2.0, unit = StandardUnit.KILOGRAM, isChecked = true)
            val item3 = ShoppingItem(id = "c3", productId = mela.id, quantity = 3.0, unit = StandardUnit.KILOGRAM, isChecked = true)
            repo.insert(item2)
            repo.insert(item3)
            vm.uiState.first { it.checkedItems.size == 2 }

            vm.onEvent(UiEvent.Checkout)
            val deadline2 = System.currentTimeMillis() + 3_000
            while (vm.uiState.value.checkoutSnackbarCounter < 2 && System.currentTimeMillis() < deadline2) {
                runCurrent()
                Thread.sleep(10)
            }
            assertEquals("Spesa conclusa (2 voci)", vm.uiState.value.checkoutSnackbarMessage)
            assertEquals(2, vm.uiState.value.checkoutSnackbarCounter)
        }

    private open class InMemoryShoppingRepo(initial: List<ShoppingItem>) : ShoppingListRepository {
        val state = MutableStateFlow(initial)
        override fun getAllItems(): Flow<List<ShoppingItem>> = state
        override fun getActiveItems(): Flow<List<ShoppingItem>> = flowOf(state.value.filterNot { it.isChecked })
        override fun getCheckedItems(): Flow<List<ShoppingItem>> = flowOf(state.value.filter { it.isChecked })
        override suspend fun insert(item: ShoppingItem) {
            state.value = state.value.filterNot { it.id == item.id } + item
        }
        override suspend fun update(item: ShoppingItem) {
            state.value = state.value.map { if (it.id == item.id) item else it }
        }
        override suspend fun delete(itemId: String) {
            state.value = state.value.filterNot { it.id == itemId }
        }
        override suspend fun getByProductId(productId: Long): ShoppingItem? =
            state.value.firstOrNull { it.productId == productId && !it.isChecked }
        override suspend fun checkout(checkedItemIds: List<String>): Boolean {
            state.value = state.value.filterNot { it.id in checkedItemIds }
            return true
        }
    }

    private class FakeCatalogRepo(
        private val products: Map<Long, CanonicalProduct>,
        private val taxonomy: List<TaxonomyLevel>,
    ) : CatalogRepository {
        override fun search(query: String): Flow<List<CanonicalProduct>> = flowOf(emptyList())
        override suspend fun getById(id: Long): CanonicalProduct? = products[id]
        override fun getTaxonomy(): Flow<List<TaxonomyLevel>> = flowOf(taxonomy)
    }

    private class FakeLearnedRulesRepo(initial: List<LearnedRule>) : LearnedRulesRepository {
        private val flow = MutableStateFlow(initial)
        override fun getAll(): Flow<List<LearnedRule>> = flow
        override suspend fun insert(rule: LearnedRule) { flow.value += rule }
        override suspend fun update(rule: LearnedRule) {
            flow.value = flow.value.map { if (it.id == rule.id) rule else it }
        }
        override suspend fun delete(ruleId: String) { flow.value = flow.value.filterNot { it.id == ruleId } }
        override suspend fun getByExpression(expression: String): LearnedRule? = null
        override suspend fun getById(ruleId: String): LearnedRule? = flow.value.firstOrNull { it.id == ruleId }
        override suspend fun getByExpressionAndProductId(expression: String, productId: Long): LearnedRule? = null
        override suspend fun upsertAtomic(rule: LearnedRule): LearnedRule = rule
    }
}
