package it.togo.app.presentation.additem

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import it.togo.app.domain.model.CanonicalProduct
import it.togo.app.domain.model.ShoppingItem
import it.togo.app.domain.model.StandardUnit
import it.togo.app.domain.model.TaxonomyLevel
import it.togo.app.domain.repository.CatalogRepository
import it.togo.app.domain.repository.ShoppingListRepository
import it.togo.app.domain.usecase.CreateCanonicalProductUseCase
import it.togo.app.domain.usecase.CreateUserLevel3UseCase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class UserProductCategoryEditTest {
    private val dispatcher = StandardTestDispatcher()

    @Before fun setup() { Dispatchers.setMain(dispatcher) }
    @After fun tearDown() { Dispatchers.resetMain() }

    @Test
    fun `prodotto utente aggiorna catalogo voce percorso e unita`() = runTest(dispatcher) {
        val taxonomy = listOf(
            TaxonomyLevel.Level1(1, "Ortofrutta", 1),
            TaxonomyLevel.Level1(2, "Surgelati", 2),
            TaxonomyLevel.Level2(10, "Ortaggi freschi", 1, 1),
            TaxonomyLevel.Level2(20, "Frutta e verdura surgelate", 1, 2),
            TaxonomyLevel.Level3(100, "Legumi freschi", 1, 10),
            TaxonomyLevel.Level3(200, "Verdure e legumi", 1, 20),
        )
        val product = CanonicalProduct(
            id = 7, name = "Fagiolini", level3Id = 100, isUserDefined = true,
            level1Id = 1, level1Name = "Ortofrutta", level2Id = 10,
            level2Name = "Ortaggi freschi", level3Name = "Legumi freschi",
        )
        val item = ShoppingItem(id = "voce", productId = 7, quantity = 1.0, unit = StandardUnit.KILOGRAM, level3Id = 100)
        val catalog = mockk<CatalogRepository>()
        val shopping = mockk<ShoppingListRepository>(relaxed = true)
        every { catalog.getTaxonomy() } returns flowOf(taxonomy)
        coEvery { catalog.getById(7) } returns product
        coEvery { catalog.updateUserProduct(7, "Fagiolini", 200) } returns true
        val vm = AddItemViewModel(
            catalogRepository = catalog, shoppingRepository = shopping,
            createProductUseCase = CreateCanonicalProductUseCase(catalog),
            createLevel3UseCase = CreateUserLevel3UseCase(catalog),
            editItem = item, ioDispatcher = dispatcher,
        )
        backgroundScope.launch { vm.uiState.collect {} }
        advanceUntilIdle()
        vm.onEvent(AddItemUiEvent.ShowCategoryCorrection)
        assertTrue(vm.uiState.value.isCategoryCorrectionVisible)
        vm.onEvent(AddItemUiEvent.CategoryCorrectionLevel1Selected(2))
        vm.onEvent(AddItemUiEvent.CategoryCorrectionLevel2Selected(20))
        vm.onEvent(AddItemUiEvent.CategoryCorrectionLevel3Selected(200))
        vm.onEvent(AddItemUiEvent.ApplyCategoryCorrection)
        advanceUntilIdle()
        coVerify { catalog.updateUserProduct(7, "Fagiolini", 200) }
        coVerify { shopping.update(match { it.id == "voce" && it.level3Id == 200L }) }
        assertEquals(200L, vm.uiState.value.selectedProduct?.level3Id)
        assertEquals(200L, vm.uiState.value.correctedLevel3Id)
        assertTrue(vm.uiState.value.compatibleUnits.isNotEmpty())
        assertFalse(vm.uiState.value.isCategoryCorrectionVisible)
    }
}
