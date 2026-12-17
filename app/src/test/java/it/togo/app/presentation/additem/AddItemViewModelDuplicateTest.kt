package it.togo.app.presentation.additem

import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import it.togo.app.domain.category.CategoryCorrection
import it.togo.app.domain.model.CanonicalProduct
import it.togo.app.domain.model.ResolutionOption
import it.togo.app.domain.model.ShoppingItem
import it.togo.app.domain.model.StandardUnit
import it.togo.app.domain.model.TaxonomyLevel
import it.togo.app.domain.repository.CatalogRepository
import it.togo.app.domain.repository.ShoppingListRepository
import it.togo.app.domain.usecase.CorrectCategoryUseCase
import it.togo.app.domain.usecase.CreateCanonicalProductUseCase
import it.togo.app.domain.usecase.CreateUserLevel3UseCase
import it.togo.app.domain.model.CatalogCategoryResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AddItemViewModelDuplicateTest {

    private val testDispatcher = StandardTestDispatcher()

    private val latte = CanonicalProduct(
        id = 1L,
        name = "Latte",
        level3Id = 10L,
        compatibleUnits = listOf(StandardUnit.LITER, StandardUnit.MILLILITER, StandardUnit.BOTTLE),
    )
    private val latteScremato = CanonicalProduct(
        id = 2L,
        name = "Latte scremato",
        level3Id = 10L,
        compatibleUnits = listOf(StandardUnit.LITER, StandardUnit.BOTTLE),
    )
    private val biscottiLatte = CanonicalProduct(
        id = 3L,
        name = "Biscotti al latte",
        level3Id = 11L,
        compatibleUnits = listOf(StandardUnit.PACKAGE),
    )

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createViewModel(
        products: List<CanonicalProduct> = listOf(biscottiLatte, latteScremato, latte),
        shoppingRepo: FakeShoppingRepo = FakeShoppingRepo(),
        correctCategoryUseCase: CorrectCategoryUseCase? = null,
    ): AddItemViewModel {
        val catalogRepo = object : CatalogRepository {
            override fun search(query: String): Flow<List<CanonicalProduct>> =
                flowOf(products.filter { it.name.contains(query.trim(), ignoreCase = true) })

            override fun searchCategories(query: String): Flow<List<CatalogCategoryResult>> = flowOf(emptyList())
            override suspend fun getById(id: Long): CanonicalProduct? = products.firstOrNull { it.id == id }
            override fun getTaxonomy(): Flow<List<TaxonomyLevel>> = flowOf(
                listOf(
                    TaxonomyLevel.Level1(id = 1L, name = "Alimentari", sortOrder = 1),
                    TaxonomyLevel.Level2(id = 2L, name = "Latticini", sortOrder = 1, level1Id = 1L),
                    TaxonomyLevel.Level3(id = 10L, name = "Latte", sortOrder = 1, level2Id = 2L),
                    TaxonomyLevel.Level3(id = 20L, name = "Bevande", sortOrder = 2, level2Id = 2L),
                ),
            )
        }
        return AddItemViewModel(
            catalogRepository = catalogRepo,
            shoppingRepository = shoppingRepo,
            createProductUseCase = CreateCanonicalProductUseCase(catalogRepo),
            createLevel3UseCase = CreateUserLevel3UseCase(catalogRepo),
            correctCategoryUseCase = correctCategoryUseCase,
            ioDispatcher = testDispatcher,
        )
    }

    @Test
    fun `conferma su prodotto attivo apre duplicatePrompt senza inserire subito`() = runTest(testDispatcher) {
        val existing = ShoppingItem(id = "e1", productId = 1L, quantity = 1.0, unit = StandardUnit.LITER, isChecked = false)
        val repo = FakeShoppingRepo(existing)
        val vm = createViewModel(shoppingRepo = repo)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }

        vm.onEvent(AddItemUiEvent.ProductSelected(latte))
        vm.onEvent(AddItemUiEvent.QuantityChanged("2"))
        vm.onEvent(AddItemUiEvent.UnitChanged(StandardUnit.LITER))
        vm.onEvent(AddItemUiEvent.Confirm)
        advanceUntilIdle()

        val prompt = vm.uiState.value.duplicatePrompt
        assertNotNull(prompt)
        assertEquals("e1", prompt?.existingItem?.id)
        assertTrue(prompt?.canSum == true)
        assertEquals(1, repo.items.value.size)
    }

    @Test
    fun `duplicato spuntato non viene sommato e torna attivo solo con sostituzione esplicita`() = runTest(testDispatcher) {
        val checked = ShoppingItem(id = "checked-1", productId = 1L, quantity = 1.0, unit = StandardUnit.LITER, isChecked = true)
        val repo = FakeShoppingRepo(checked)
        val vm = createViewModel(shoppingRepo = repo)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }

        vm.onEvent(AddItemUiEvent.ProductSelected(latte))
        vm.onEvent(AddItemUiEvent.QuantityChanged("500"))
        vm.onEvent(AddItemUiEvent.UnitChanged(StandardUnit.MILLILITER))
        vm.onEvent(AddItemUiEvent.Confirm)
        advanceUntilIdle()

        val prompt = vm.uiState.value.duplicatePrompt
        assertNotNull(prompt)
        assertTrue(prompt!!.existingItem.isChecked)
        assertFalse(prompt.canSum)

        vm.onEvent(AddItemUiEvent.ResolveDuplicate(ResolutionOption.REPLACE))
        advanceUntilIdle()

        assertNull(vm.uiState.value.duplicatePrompt)
        assertEquals(1, repo.items.value.size)
        val updated = repo.items.value.first()
        assertFalse(updated.isChecked)
        assertEquals(500.0, updated.quantity, 0.001)
        assertEquals(StandardUnit.MILLILITER, updated.unit)
    }

    @Test
    fun `ResolveDuplicate REPLACE e SEPARATE preservano overrideLevel3Id`() = runTest(testDispatcher) {
        val existing = ShoppingItem(id = "e1", productId = 1L, quantity = 1.0, unit = StandardUnit.LITER, level3Id = 20L)
        val repo = FakeShoppingRepo(existing)
        val correctUseCase = mockk<CorrectCategoryUseCase>(relaxed = true)
        coEvery { correctUseCase.invoke(any(), any()) } returns CategoryCorrection(
            originalLevel3Id = 10L,
            correctedLevel3Id = 20L,
            product = latte,
        )
        val vm = createViewModel(shoppingRepo = repo, correctCategoryUseCase = correctUseCase)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }

        vm.onEvent(AddItemUiEvent.ProductSelected(latte))
        vm.onEvent(AddItemUiEvent.ShowCategoryCorrection)
        vm.onEvent(AddItemUiEvent.CategoryCorrectionLevel1Selected(1L))
        vm.onEvent(AddItemUiEvent.CategoryCorrectionLevel2Selected(2L))
        vm.onEvent(AddItemUiEvent.CategoryCorrectionLevel3Selected(20L))
        vm.onEvent(AddItemUiEvent.ApplyCategoryCorrection)
        advanceUntilIdle()
        vm.onEvent(AddItemUiEvent.QuantityChanged("3"))
        vm.onEvent(AddItemUiEvent.UnitChanged(StandardUnit.BOTTLE))
        vm.onEvent(AddItemUiEvent.Confirm)
        advanceUntilIdle()

        assertNotNull(vm.uiState.value.duplicatePrompt)
        vm.onEvent(AddItemUiEvent.ResolveDuplicate(ResolutionOption.REPLACE))
        advanceUntilIdle()

        assertEquals(1, repo.items.value.size)
        assertEquals(3.0, repo.items.value.first().quantity, 0.001)
        assertEquals(20L, repo.items.value.first().level3Id)

        // SEPARATE crea una nuova voce mantenendo esistente + override
        vm.onEvent(AddItemUiEvent.ProductSelected(latte))
        vm.onEvent(AddItemUiEvent.ShowCategoryCorrection)
        vm.onEvent(AddItemUiEvent.CategoryCorrectionLevel1Selected(1L))
        vm.onEvent(AddItemUiEvent.CategoryCorrectionLevel2Selected(2L))
        vm.onEvent(AddItemUiEvent.CategoryCorrectionLevel3Selected(20L))
        vm.onEvent(AddItemUiEvent.ApplyCategoryCorrection)
        advanceUntilIdle()
        vm.onEvent(AddItemUiEvent.QuantityChanged("2"))
        vm.onEvent(AddItemUiEvent.UnitChanged(StandardUnit.LITER))
        vm.onEvent(AddItemUiEvent.Confirm)
        advanceUntilIdle()

        vm.onEvent(AddItemUiEvent.ResolveDuplicate(ResolutionOption.SEPARATE))
        advanceUntilIdle()

        assertEquals(2, repo.items.value.size)
        assertEquals(20L, repo.items.value.last().level3Id)
    }

    @Test
    fun `CANCEL e DismissDuplicateResolution chiudono prompt senza salvare`() = runTest(testDispatcher) {
        val existing = ShoppingItem(id = "e1", productId = 1L, quantity = 1.0, unit = StandardUnit.LITER)
        val repo = FakeShoppingRepo(existing)
        val vm = createViewModel(shoppingRepo = repo)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }

        vm.onEvent(AddItemUiEvent.ProductSelected(latte))
        vm.onEvent(AddItemUiEvent.QuantityChanged("2"))
        vm.onEvent(AddItemUiEvent.UnitChanged(StandardUnit.LITER))
        vm.onEvent(AddItemUiEvent.Confirm)
        advanceUntilIdle()
        assertNotNull(vm.uiState.value.duplicatePrompt)

        vm.onEvent(AddItemUiEvent.ResolveDuplicate(ResolutionOption.CANCEL))
        advanceUntilIdle()
        assertNull(vm.uiState.value.duplicatePrompt)
        assertEquals(1, repo.items.value.size)

        vm.onEvent(AddItemUiEvent.Confirm)
        advanceUntilIdle()
        assertNotNull(vm.uiState.value.duplicatePrompt)

        vm.onEvent(AddItemUiEvent.DismissDuplicateResolution)
        advanceUntilIdle()
        assertNull(vm.uiState.value.duplicatePrompt)
        assertEquals(1, repo.items.value.size)
    }

    @Test
    fun `mockk relaxed senza stub non fa scattare falso duplicato`() = runTest(testDispatcher) {
        val relaxedRepo = mockk<ShoppingListRepository>(relaxed = true)
        every { relaxedRepo.getAllItems() } returns flowOf(emptyList())
        every { relaxedRepo.getActiveItems() } returns flowOf(emptyList())
        every { relaxedRepo.getCheckedItems() } returns flowOf(emptyList())
        coEvery { relaxedRepo.getLastAttributes(any()) } returns null

        val savedEvents = mutableListOf<Unit>()
        val vm = createViewModel(shoppingRepo = FakeShoppingRepo()) // Verify via real fake first, then relaxed
        val relaxedVm = AddItemViewModel(
            catalogRepository = object : CatalogRepository {
                override fun search(query: String): Flow<List<CanonicalProduct>> = flowOf(emptyList())
                override fun searchCategories(query: String): Flow<List<CatalogCategoryResult>> = flowOf(emptyList())
                override suspend fun getById(id: Long): CanonicalProduct? = latte
                override fun getTaxonomy(): Flow<List<TaxonomyLevel>> = flowOf(emptyList())
            },
            shoppingRepository = relaxedRepo,
            createProductUseCase = mockk(relaxed = true),
            createLevel3UseCase = mockk(relaxed = true),
            ioDispatcher = testDispatcher,
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { relaxedVm.uiState.collect {} }
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { relaxedVm.saved.collect { savedEvents += it } }

        relaxedVm.onEvent(AddItemUiEvent.ProductSelected(latte))
        relaxedVm.onEvent(AddItemUiEvent.Confirm)
        advanceUntilIdle()

        assertNull(relaxedVm.uiState.value.duplicatePrompt)
        assertEquals(1, savedEvents.size)
    }

    @Test
    fun `ricerca testuale ordina match esatto poi prefisso poi sottostringa`() = runTest(testDispatcher) {
        val vm = createViewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }

        vm.onEvent(AddItemUiEvent.SearchQueryChanged("latte"))
        advanceTimeBy(400L)
        advanceUntilIdle()

        assertEquals(listOf("Latte", "Latte scremato", "Biscotti al latte"), vm.uiState.value.searchResults.map { it.name })
    }

    private class FakeShoppingRepo(vararg initial: ShoppingItem) : ShoppingListRepository {
        val items = MutableStateFlow(initial.toList())
        override fun getAllItems(): Flow<List<ShoppingItem>> = items
        override fun getActiveItems(): Flow<List<ShoppingItem>> = items.map { list -> list.filter { !it.isChecked } }
        override fun getCheckedItems(): Flow<List<ShoppingItem>> = items.map { list -> list.filter { it.isChecked } }
        override suspend fun insert(item: ShoppingItem) { items.value = items.value + item }
        override suspend fun update(item: ShoppingItem) {
            items.value = items.value.map { if (it.id == item.id) item else it }
        }
        override suspend fun delete(itemId: String) {
            items.value = items.value.filterNot { it.id == itemId }
        }
        override suspend fun getByProductId(productId: Long): ShoppingItem? =
            items.value.firstOrNull { it.productId == productId && !it.isChecked }
        override suspend fun getAnyByProductId(productId: Long): ShoppingItem? =
            items.value.firstOrNull { it.productId == productId }
        override suspend fun checkout(checkedItemIds: List<String>): Boolean = true
    }
}
