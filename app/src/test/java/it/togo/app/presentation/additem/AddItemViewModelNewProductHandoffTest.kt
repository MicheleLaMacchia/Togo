package it.togo.app.presentation.additem

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import it.togo.app.domain.model.CanonicalProduct
import it.togo.app.domain.model.StandardUnit
import it.togo.app.domain.model.TaxonomyLevel
import it.togo.app.domain.parser.ParsedCommand
import it.togo.app.domain.repository.CatalogRepository
import it.togo.app.domain.repository.ShoppingListRepository
import it.togo.app.domain.usecase.CreateCanonicalProductUseCase
import it.togo.app.domain.usecase.CreateUserLevel3UseCase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AddItemViewModelNewProductHandoffTest {

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setup() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `initialOpenNewProductForm apre direttamente NewProductForm con nome e attributi precompilati e li mantiene dopo creazione`() = runTest {
        val l1 = TaxonomyLevel.Level1(id = 1L, name = "Alimentari", sortOrder = 1)
        val l2 = TaxonomyLevel.Level2(id = 2L, level1Id = 1L, name = "Latticini e Formaggi", sortOrder = 1)
        val l3 = TaxonomyLevel.Level3(id = 3L, level2Id = 2L, name = "Formaggi freschi", sortOrder = 1)
        val createdProduct = CanonicalProduct(
            id = 999L,
            name = "Burrata al tartufo",
            level3Id = 3L,
            isUserDefined = true,
            level3Name = "Formaggi freschi",
            compatibleUnits = listOf(StandardUnit.PACKAGE, StandardUnit.PIECE, StandardUnit.GRAM),
        )

        val catalogRepo = mockk<CatalogRepository>(relaxed = true)
        val shoppingRepo = mockk<ShoppingListRepository>(relaxed = true)
        every { catalogRepo.getTaxonomy() } returns flowOf(listOf(l1, l2, l3))
        every { catalogRepo.search(any()) } returns flowOf(emptyList())
        coEvery { catalogRepo.getByLevel3(3L) } returns emptyList()
        coEvery { catalogRepo.insertProduct("Burrata al tartufo", 3L) } returns createdProduct
        every { shoppingRepo.getAllItems() } returns flowOf(emptyList())
        coEvery { shoppingRepo.getLastAttributes(999L) } returns null

        val vm = AddItemViewModel(
            catalogRepository = catalogRepo,
            shoppingRepository = shoppingRepo,
            createProductUseCase = CreateCanonicalProductUseCase(catalogRepo),
            createLevel3UseCase = CreateUserLevel3UseCase(catalogRepo),
            ioDispatcher = dispatcher,
            initialVoiceCommand = ParsedCommand(
                productName = "burrata al tartufo",
                quantity = 2.0,
                unit = StandardUnit.PACKAGE,
                brand = "Caseificio",
            ),
            initialOpenNewProductForm = true,
        )

        val collectJob = launch { vm.uiState.collect() }
        advanceUntilIdle()

        val initial = vm.uiState.value
        assertTrue(initial.isNewProductFormVisible)
        assertEquals("Burrata al tartufo", initial.newProductName)

        vm.onEvent(AddItemUiEvent.NewProductLevel1Selected(1L))
        vm.onEvent(AddItemUiEvent.NewProductLevel2Selected(2L))
        vm.onEvent(AddItemUiEvent.NewProductLevel3Selected(3L))
        vm.onEvent(AddItemUiEvent.CreateNewProduct)
        advanceUntilIdle()

        val afterCreate = vm.uiState.value
        assertEquals(createdProduct, afterCreate.selectedProduct)
        assertEquals(2, afterCreate.currentStep)
        assertEquals("2", afterCreate.quantityText)
        assertEquals(StandardUnit.PACKAGE, afterCreate.selectedUnit)
        assertEquals("Caseificio", afterCreate.brand)

        vm.onEvent(AddItemUiEvent.Confirm)
        advanceUntilIdle()

        coVerify {
            shoppingRepo.insert(
                match {
                    it.productId == 999L &&
                        it.quantity == 2.0 &&
                        it.unit == StandardUnit.PACKAGE &&
                        it.brand == "Caseificio" &&
                        it.productName == "Burrata al tartufo"
                },
            )
        }
        collectJob.cancel()
    }
}
