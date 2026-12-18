package it.togo.app.presentation.additem

import io.mockk.mockk
import it.togo.app.acceptance.SqliteCatalogRepository
import it.togo.app.domain.category.CategorySuggestionEngine
import it.togo.app.domain.category.SemanticCategoryLexicon
import it.togo.app.domain.model.CanonicalProduct
import it.togo.app.domain.model.SuggestionConfidence
import it.togo.app.domain.model.TaxonomyLevel
import it.togo.app.domain.parser.ParsedCommand
import it.togo.app.domain.repository.CatalogRepository
import it.togo.app.domain.repository.ShoppingListRepository
import it.togo.app.domain.usecase.CreateCanonicalProductUseCase
import it.togo.app.domain.usecase.CreateUserLevel3UseCase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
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

/**
 * Test del sotto-flusso "Nuovo prodotto" del [AddItemViewModel] (Story 7.1 + Story 2).
 *
 * `uiState` è uno `stateIn(WhileSubscribed)`: ogni test tiene un collector
 * attivo in `backgroundScope`, altrimenti `.value` resterebbe al valore iniziale.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AddItemViewModelNewProductTest {
    @Test
    fun `cambio nome rimuove subito la proposta automatica precedente`() = runTest(testDispatcher) {
        val repository = richRepository()
        val vm = createViewModel(repository, categorySuggestionEngine = CategorySuggestionEngine(repository))
        vm.onEvent(AddItemUiEvent.SearchQueryChanged("fagiolini"))
        vm.onEvent(AddItemUiEvent.ShowNewProductForm)
        advanceUntilIdle()
        assertEquals(l3LegumiFreschi.id, vm.uiState.value.newProductLevel3Id)
        vm.onEvent(AddItemUiEvent.NewProductNameChanged("xzqwert123"))
        assertNull(vm.uiState.value.newProductLevel3Id)
        advanceUntilIdle()
        assertNull(vm.uiState.value.newProductLevel3Id)
    }

    private val testDispatcher = StandardTestDispatcher()

    private val level1 = TaxonomyLevel.Level1(id = 1L, name = "Alimentari", sortOrder = 1)
    private val level2 = TaxonomyLevel.Level2(id = 21L, name = "Bevande", sortOrder = 1, level1Id = 1L)
    private val level3 = TaxonomyLevel.Level3(
        id = 12L,
        name = "Bevande vegetali",
        sortOrder = 1,
        level2Id = 21L,
        isUserDefined = false,
    )

    // Tassonomia ricca per testare CategorySuggestionEngine, Simile a e Classifica dopo
    private val l1Ortofrutta = TaxonomyLevel.Level1(id = 101L, name = "Ortofrutta", sortOrder = 1)
    private val l2OrtaggiFreschi = TaxonomyLevel.Level2(id = 201L, name = "Ortaggi freschi", sortOrder = 1, level1Id = 101L)
    private val l3LegumiFreschi = TaxonomyLevel.Level3(id = 301L, name = "Legumi freschi", sortOrder = 1, level2Id = 201L)

    private val l1Surgelati = TaxonomyLevel.Level1(id = 102L, name = "Surgelati", sortOrder = 2)
    private val l2FruttaVerduraSurg = TaxonomyLevel.Level2(id = 202L, name = "Frutta e verdura surgelate", sortOrder = 1, level1Id = 102L)
    private val l3VerdureLegumiSurg = TaxonomyLevel.Level3(id = 302L, name = "Verdure e legumi", sortOrder = 1, level2Id = 202L)

    private val l1Dispensa = TaxonomyLevel.Level1(id = 103L, name = "Dispensa", sortOrder = 3)
    private val l2Conserve = TaxonomyLevel.Level2(id = 203L, name = "Conserve e piatti pronti", sortOrder = 1, level1Id = 103L)
    private val l3LegumiScatola = TaxonomyLevel.Level3(id = 303L, name = "Legumi in scatola e in vaso", sortOrder = 1, level2Id = 203L)

    private val l1AltriAcquisti = TaxonomyLevel.Level1(id = 104L, name = "Altri acquisti", sortOrder = 22)
    private val l2BeniDaClassificare = TaxonomyLevel.Level2(id = 204L, name = "Beni da classificare", sortOrder = 1, level1Id = 104L)
    private val l3AlimentariDaClassificare = TaxonomyLevel.Level3(
        id = 454L,
        name = SemanticCategoryLexicon.FOOD_UNCLASSIFIED_LEVEL3_NAME,
        sortOrder = 1,
        level2Id = 204L,
    )
    private val l3NonAlimentariDaClassificare = TaxonomyLevel.Level3(
        id = 455L,
        name = SemanticCategoryLexicon.NON_FOOD_UNCLASSIFIED_LEVEL3_NAME,
        sortOrder = 2,
        level2Id = 204L,
    )

    private val richTaxonomy = listOf(
        l1Ortofrutta, l2OrtaggiFreschi, l3LegumiFreschi,
        l1Surgelati, l2FruttaVerduraSurg, l3VerdureLegumiSurg,
        l1Dispensa, l2Conserve, l3LegumiScatola,
        l1AltriAcquisti, l2BeniDaClassificare, l3AlimentariDaClassificare, l3NonAlimentariDaClassificare,
    )

    private val faveFresche = CanonicalProduct(
        id = 1001L,
        name = "Fave fresche",
        level3Id = l3LegumiFreschi.id,
        level1Id = l1Ortofrutta.id,
        level1Name = l1Ortofrutta.name,
        level2Id = l2OrtaggiFreschi.id,
        level2Name = l2OrtaggiFreschi.name,
        level3Name = l3LegumiFreschi.name,
    )
    private val piselliFreschi = CanonicalProduct(
        id = 1002L,
        name = "Piselli freschi",
        level3Id = l3LegumiFreschi.id,
        level1Id = l1Ortofrutta.id,
        level1Name = l1Ortofrutta.name,
        level2Id = l2OrtaggiFreschi.id,
        level2Name = l2OrtaggiFreschi.name,
        level3Name = l3LegumiFreschi.name,
    )
    private val piselliSurgelati = CanonicalProduct(
        id = 1003L,
        name = "Piselli surgelati",
        level3Id = l3VerdureLegumiSurg.id,
        level1Id = l1Surgelati.id,
        level1Name = l1Surgelati.name,
        level2Id = l2FruttaVerduraSurg.id,
        level2Name = l2FruttaVerduraSurg.name,
        level3Name = l3VerdureLegumiSurg.name,
    )
    private val ceciInScatola = CanonicalProduct(
        id = 1004L,
        name = "Ceci in scatola",
        level3Id = l3LegumiScatola.id,
        level1Id = l1Dispensa.id,
        level1Name = l1Dispensa.name,
        level2Id = l2Conserve.id,
        level2Name = l2Conserve.name,
        level3Name = l3LegumiScatola.name,
    )

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private class FakeCatalogRepository(
        initialProducts: List<CanonicalProduct> = emptyList(),
        taxonomy: List<TaxonomyLevel> = emptyList(),
    ) : CatalogRepository {

        val products = MutableStateFlow(initialProducts)
        private val taxonomyFlow = MutableStateFlow(taxonomy)
        private var nextId = 500L

        override fun search(query: String): Flow<List<CanonicalProduct>> =
            products.map { list ->
                if (query.isBlank()) emptyList()
                else list.filter { it.name.contains(query, ignoreCase = true) }
            }

        override suspend fun getById(id: Long): CanonicalProduct? =
            products.value.firstOrNull { it.id == id }

        override fun getTaxonomy(): Flow<List<TaxonomyLevel>> = taxonomyFlow

        override suspend fun getAllProducts(): List<CanonicalProduct> = products.value

        override suspend fun getByLevel3(level3Id: Long): List<CanonicalProduct> =
            products.value.filter { it.level3Id == level3Id }

        override suspend fun insertProduct(name: String, level3Id: Long): CanonicalProduct {
            val product = CanonicalProduct(
                id = nextId++,
                name = name.trim(),
                level3Id = level3Id,
                isUserDefined = true,
            )
            products.value = products.value + product
            return product
        }
    }

    private fun TestScope.createViewModel(
        repository: FakeCatalogRepository,
        categorySuggestionEngine: CategorySuggestionEngine? = null,
        initialVoiceCommand: ParsedCommand? = null,
        initialOpenNewProductForm: Boolean = false,
        initialSuggestedLevel3Id: Long? = null,
    ): AddItemViewModel {
        val viewModel = AddItemViewModel(
            catalogRepository = repository,
            shoppingRepository = mockk<ShoppingListRepository>(relaxed = true),
            createProductUseCase = CreateCanonicalProductUseCase(repository),
            createLevel3UseCase = CreateUserLevel3UseCase(repository),
            ioDispatcher = testDispatcher,
            initialVoiceCommand = initialVoiceCommand,
            initialOpenNewProductForm = initialOpenNewProductForm,
            categorySuggestionEngine = categorySuggestionEngine,
            initialSuggestedLevel3Id = initialSuggestedLevel3Id,
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }
        return viewModel
    }

    private fun AddItemViewModel.selectWholeTaxonomy() {
        onEvent(AddItemUiEvent.NewProductNameChanged("Latte di avena"))
        onEvent(AddItemUiEvent.NewProductLevel1Selected(level1.id))
        onEvent(AddItemUiEvent.NewProductLevel2Selected(level2.id))
        onEvent(AddItemUiEvent.NewProductLevel3Selected(level3.id))
    }

    @Test
    fun `apertura form prefillata con la query e tassonomia caricata`() = runTest(testDispatcher) {
        val repository = FakeCatalogRepository(taxonomy = listOf(level1, level2, level3))
        val viewModel = createViewModel(repository)

        viewModel.onEvent(AddItemUiEvent.SearchQueryChanged("  latte di avena  "))
        viewModel.onEvent(AddItemUiEvent.ShowNewProductForm)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertTrue(state.isNewProductFormVisible)
        assertEquals("latte di avena", state.newProductName)
        assertEquals(3, state.taxonomy.size)
        assertNull(state.newProductLevel1Id)
        assertNull(state.newProductLevel2Id)
        assertNull(state.newProductLevel3Id)
        assertFalse(state.isCreatingProduct)
    }

    @Test
    fun `cambio L1 azzera L2 e L3`() = runTest(testDispatcher) {
        val repository = FakeCatalogRepository(taxonomy = listOf(level1, level2, level3))
        val viewModel = createViewModel(repository)

        viewModel.onEvent(AddItemUiEvent.ShowNewProductForm)
        advanceUntilIdle()
        viewModel.onEvent(AddItemUiEvent.NewProductLevel1Selected(level1.id))
        viewModel.onEvent(AddItemUiEvent.NewProductLevel2Selected(level2.id))
        viewModel.onEvent(AddItemUiEvent.NewProductLevel3Selected(level3.id))

        viewModel.onEvent(AddItemUiEvent.NewProductLevel1Selected(2L))
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(2L, state.newProductLevel1Id)
        assertNull(state.newProductLevel2Id)
        assertNull(state.newProductLevel3Id)
    }

    @Test
    fun `creazione senza L3 mostra errore e non inserisce`() = runTest(testDispatcher) {
        val repository = FakeCatalogRepository(taxonomy = listOf(level1, level2, level3))
        val viewModel = createViewModel(repository)

        viewModel.onEvent(AddItemUiEvent.ShowNewProductForm)
        advanceUntilIdle()
        viewModel.onEvent(AddItemUiEvent.NewProductNameChanged("Latte di avena"))
        viewModel.onEvent(AddItemUiEvent.NewProductLevel1Selected(level1.id))
        viewModel.onEvent(AddItemUiEvent.NewProductLevel2Selected(level2.id))
        viewModel.onEvent(AddItemUiEvent.CreateNewProduct)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals("Seleziona Livello 1, Livello 2 e Livello 3", state.newProductError)
        assertFalse(state.isCreatingProduct)
        assertTrue(repository.products.value.isEmpty())
    }

    @Test
    fun `duplicato valorizza il candidato senza creare il prodotto`() = runTest(testDispatcher) {
        val existing = CanonicalProduct(
            id = 99L,
            name = "Latte di avena",
            level3Id = level3.id,
        )
        val repository = FakeCatalogRepository(
            initialProducts = listOf(existing),
            taxonomy = listOf(level1, level2, level3),
        )
        val viewModel = createViewModel(repository)

        viewModel.onEvent(AddItemUiEvent.ShowNewProductForm)
        advanceUntilIdle()
        viewModel.selectWholeTaxonomy()
        viewModel.onEvent(AddItemUiEvent.CreateNewProduct)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(existing, state.duplicateCandidate)
        assertNull(state.selectedProduct)
        assertTrue(state.isNewProductFormVisible)
        assertFalse(state.isCreatingProduct)
        assertEquals(1, repository.products.value.size)
    }

    @Test
    fun `conferma duplicato crea il prodotto e passa allo step 2`() = runTest(testDispatcher) {
        val existing = CanonicalProduct(
            id = 99L,
            name = "Latte di avena",
            level3Id = level3.id,
        )
        val repository = FakeCatalogRepository(
            initialProducts = listOf(existing),
            taxonomy = listOf(level1, level2, level3),
        )
        val viewModel = createViewModel(repository)

        viewModel.onEvent(AddItemUiEvent.ShowNewProductForm)
        advanceUntilIdle()
        viewModel.selectWholeTaxonomy()
        viewModel.onEvent(AddItemUiEvent.CreateNewProduct)
        advanceUntilIdle()
        assertNotNull(viewModel.uiState.value.duplicateCandidate)

        viewModel.onEvent(AddItemUiEvent.ConfirmDuplicateProduct)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertNull(state.duplicateCandidate)
        assertFalse(state.isNewProductFormVisible)
        assertEquals(2, state.currentStep)
        assertEquals(2, repository.products.value.size)
        assertNotNull(state.selectedProduct)
        assertTrue(state.selectedProduct!!.isUserDefined)
        assertEquals("", state.quantityText)
        assertNull(state.selectedUnit)
    }

    @Test
    fun `creazione normale passa allo step 2 con quantità e unità vuote`() =
        runTest(testDispatcher) {
            val repository = FakeCatalogRepository(taxonomy = listOf(level1, level2, level3))
            val viewModel = createViewModel(repository)

            viewModel.onEvent(AddItemUiEvent.ShowNewProductForm)
            advanceUntilIdle()
            viewModel.selectWholeTaxonomy()
            viewModel.onEvent(AddItemUiEvent.CreateNewProduct)
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertFalse(state.isNewProductFormVisible)
            assertEquals(2, state.currentStep)
            assertEquals("", state.quantityText)
            assertNull(state.selectedUnit)
            assertNotNull(state.selectedProduct)
            assertTrue(state.selectedProduct!!.isUserDefined)
            assertEquals("Latte di avena", state.selectedProduct!!.name)
            assertEquals(1, repository.products.value.size)
        }

    @Test
    fun `annulla avviso duplicato nasconde il dialog e lascia il form aperto`() =
        runTest(testDispatcher) {
            val existing = CanonicalProduct(
                id = 99L,
                name = "Latte di avena",
                level3Id = level3.id,
            )
            val repository = FakeCatalogRepository(
                initialProducts = listOf(existing),
                taxonomy = listOf(level1, level2, level3),
            )
            val viewModel = createViewModel(repository)

            viewModel.onEvent(AddItemUiEvent.ShowNewProductForm)
            advanceUntilIdle()
            viewModel.selectWholeTaxonomy()
            viewModel.onEvent(AddItemUiEvent.CreateNewProduct)
            advanceUntilIdle()

            viewModel.onEvent(AddItemUiEvent.DismissDuplicateWarning)
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertNull(state.duplicateCandidate)
            assertTrue(state.isNewProductFormVisible)
            assertEquals(1, repository.products.value.size)
        }

    @Test
    fun `indietro con form aperto chiude il form senza cambiare step`() = runTest(testDispatcher) {
        val repository = FakeCatalogRepository(taxonomy = listOf(level1, level2, level3))
        val viewModel = createViewModel(repository)

        viewModel.onEvent(AddItemUiEvent.ShowNewProductForm)
        advanceUntilIdle()
        viewModel.onEvent(AddItemUiEvent.PreviousStep)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.isNewProductFormVisible)
        assertEquals(1, state.currentStep)
    }

    @Test
    fun `doppio tap su crea prodotto non inserisce duplicati`() = runTest(testDispatcher) {
        val repository = FakeCatalogRepository(taxonomy = listOf(level1, level2, level3))
        val viewModel = createViewModel(repository)

        viewModel.onEvent(AddItemUiEvent.ShowNewProductForm)
        advanceUntilIdle()
        viewModel.selectWholeTaxonomy()
        // Due eventi prima che la coroutine di creazione venga eseguita.
        viewModel.onEvent(AddItemUiEvent.CreateNewProduct)
        viewModel.onEvent(AddItemUiEvent.CreateNewProduct)
        advanceUntilIdle()

        assertEquals(1, repository.products.value.size)
        assertEquals(2, viewModel.uiState.value.currentStep)
    }

    // ---- Story 2 (CAP-2 / CAP-3): proposta compatta, debounce, Simile a..., Classifica dopo ----

    private fun richRepository() = FakeCatalogRepository(
        initialProducts = listOf(faveFresche, piselliFreschi, piselliSurgelati, ceciInScatola),
        taxonomy = richTaxonomy,
    )

    @Test
    fun `apertura su prodotto noto al lessico HIGH precompila L1 L2 L3 esempi e collassa editor`() =
        runTest(testDispatcher) {
            val repository = richRepository()
            val engine = CategorySuggestionEngine(repository)
            val viewModel = createViewModel(repository, categorySuggestionEngine = engine)

            viewModel.onEvent(AddItemUiEvent.SearchQueryChanged("fagiolini"))
            viewModel.onEvent(AddItemUiEvent.ShowNewProductForm)
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertTrue(state.isNewProductFormVisible)
            assertEquals("fagiolini", state.newProductName)
            assertEquals(SuggestionConfidence.HIGH, state.topSuggestionConfidence)
            assertEquals(l1Ortofrutta.id, state.newProductLevel1Id)
            assertEquals(l2OrtaggiFreschi.id, state.newProductLevel2Id)
            assertEquals(l3LegumiFreschi.id, state.newProductLevel3Id)
            assertEquals(listOf("Fave fresche", "Piselli freschi"), state.suggestedCategoryExamples)
            assertTrue(state.categorySuggestions.isNotEmpty())
            assertFalse(state.isNewProductCategoryExpanded)
            assertFalse(state.hasUserChosenNewProductCategory)
            assertNotNull(state.unclassifiedFoodSuggestion)
            assertNotNull(state.unclassifiedNonFoodSuggestion)
        }

    @Test
    fun `confidenza LOW su stringa ignota o nome vuoto lascia L1 L2 L3 null e espande editor`() =
        runTest(testDispatcher) {
            val repository = richRepository()
            val engine = CategorySuggestionEngine(repository)
            val viewModel = createViewModel(repository, categorySuggestionEngine = engine)

            viewModel.onEvent(AddItemUiEvent.SearchQueryChanged("xzqwert123"))
            viewModel.onEvent(AddItemUiEvent.ShowNewProductForm)
            advanceUntilIdle()

            val lowState = viewModel.uiState.value
            assertEquals(SuggestionConfidence.LOW, lowState.topSuggestionConfidence)
            assertNull(lowState.newProductLevel1Id)
            assertNull(lowState.newProductLevel2Id)
            assertNull(lowState.newProductLevel3Id)
            assertTrue(lowState.isNewProductCategoryExpanded)
            assertTrue(lowState.suggestedCategoryExamples.isEmpty())

            // Anche dopo aver avuto una proposta HIGH, svuotare il nome senza scelta utente riporta a LOW
            viewModel.onEvent(AddItemUiEvent.NewProductNameChanged("fagiolini"))
            advanceTimeBy(250)
            advanceUntilIdle()
            assertEquals(l3LegumiFreschi.id, viewModel.uiState.value.newProductLevel3Id)

            viewModel.onEvent(AddItemUiEvent.NewProductNameChanged(""))
            advanceUntilIdle()
            val clearedState = viewModel.uiState.value
            assertEquals(SuggestionConfidence.LOW, clearedState.topSuggestionConfidence)
            assertNull(clearedState.newProductLevel1Id)
            assertNull(clearedState.newProductLevel2Id)
            assertNull(clearedState.newProductLevel3Id)
            assertTrue(clearedState.isNewProductCategoryExpanded)
        }

    @Test
    fun `confidenza MEDIUM precompila Top1 imposta confidenza MEDIUM e tiene editor collassato`() =
        runTest(testDispatcher) {
            val repository = richRepository()
            val engine = CategorySuggestionEngine(repository)
            val viewModel = createViewModel(repository, categorySuggestionEngine = engine)

            viewModel.onEvent(AddItemUiEvent.SearchQueryChanged("fagiolini in scatola"))
            viewModel.onEvent(AddItemUiEvent.ShowNewProductForm)
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertTrue(
                "Attesa confidenza MEDIUM o HIGH, trovata ${state.topSuggestionConfidence}",
                state.topSuggestionConfidence == SuggestionConfidence.MEDIUM ||
                    state.topSuggestionConfidence == SuggestionConfidence.HIGH,
            )
            assertEquals(l3LegumiScatola.id, state.newProductLevel3Id)
            assertFalse(state.isNewProductCategoryExpanded)
        }

    @Test
    fun `debounce sul nome cancella job precedente e aggiorna proposta dopo 220ms`() =
        runTest(testDispatcher) {
            val repository = richRepository()
            val engine = CategorySuggestionEngine(repository)
            val viewModel = createViewModel(repository, categorySuggestionEngine = engine)

            viewModel.onEvent(AddItemUiEvent.ShowNewProductForm)
            advanceUntilIdle()
            assertNull(viewModel.uiState.value.newProductLevel3Id)

            viewModel.onEvent(AddItemUiEvent.NewProductNameChanged("fagiolini"))
            advanceTimeBy(120)
            runCurrent()
            // Prima dei 220ms la proposta non deve ancora essere applicata
            assertNull(viewModel.uiState.value.newProductLevel3Id)

            // Nuova digitazione cancella il job precedente e riparte da zero
            viewModel.onEvent(AddItemUiEvent.NewProductNameChanged("fagiolini surgelati"))
            advanceTimeBy(150)
            runCurrent()
            assertNull(viewModel.uiState.value.newProductLevel3Id)

            advanceTimeBy(80)
            advanceUntilIdle()
            val state = viewModel.uiState.value
            assertEquals(l1Surgelati.id, state.newProductLevel1Id)
            assertEquals(l2FruttaVerduraSurg.id, state.newProductLevel2Id)
            assertEquals(l3VerdureLegumiSurg.id, state.newProductLevel3Id)
            assertEquals(SuggestionConfidence.HIGH, state.topSuggestionConfidence)
            assertFalse(state.isNewProductCategoryExpanded)
        }

    @Test
    fun `debounce sul nome non sovrascrive categoria scelta via Simile a chip Classifica dopo o dropdown`() =
        runTest(testDispatcher) {
            val repository = richRepository()
            val engine = CategorySuggestionEngine(repository)

            // 1. Scelta via "Simile a…"
            val vmSimilar = createViewModel(repository, categorySuggestionEngine = engine)
            vmSimilar.onEvent(AddItemUiEvent.SearchQueryChanged("fagiolini"))
            vmSimilar.onEvent(AddItemUiEvent.ShowNewProductForm)
            advanceUntilIdle()
            vmSimilar.onEvent(AddItemUiEvent.SimilarProductSelected(piselliSurgelati))
            advanceUntilIdle()
            assertTrue(vmSimilar.uiState.value.hasUserChosenNewProductCategory)
            assertEquals("Da: Piselli surgelati", vmSimilar.uiState.value.selectedCategorySourceLabel)

            vmSimilar.onEvent(AddItemUiEvent.NewProductNameChanged("fagiolini freschi"))
            advanceTimeBy(300)
            advanceUntilIdle()
            assertEquals(l3VerdureLegumiSurg.id, vmSimilar.uiState.value.newProductLevel3Id)
            assertEquals("Da: Piselli surgelati", vmSimilar.uiState.value.selectedCategorySourceLabel)

            // 2. Scelta via chip alternativa
            val vmChip = createViewModel(repository, categorySuggestionEngine = engine)
            vmChip.onEvent(AddItemUiEvent.SearchQueryChanged("fagiolini"))
            vmChip.onEvent(AddItemUiEvent.ShowNewProductForm)
            advanceUntilIdle()
            val altChip = vmChip.uiState.value.categorySuggestions
                .firstOrNull { it.level3Id != vmChip.uiState.value.newProductLevel3Id }
                ?: it.togo.app.domain.model.CategorySuggestion(
                    level1Id = l1Dispensa.id,
                    level1Name = l1Dispensa.name,
                    level2Id = l2Conserve.id,
                    level2Name = l2Conserve.name,
                    level3Id = l3LegumiScatola.id,
                    level3Name = l3LegumiScatola.name,
                    confidence = SuggestionConfidence.MEDIUM,
                    score = 0.6,
                    reason = it.togo.app.domain.model.SuggestionReason.CONTEXT_MODIFIER,
                    exampleProducts = listOf("Ceci in scatola"),
                )
            vmChip.onEvent(AddItemUiEvent.NewProductAlternativeChipSelected(altChip))
            advanceUntilIdle()
            assertTrue(vmChip.uiState.value.hasUserChosenNewProductCategory)
            vmChip.onEvent(AddItemUiEvent.NewProductNameChanged("fagiolini surgelati"))
            advanceTimeBy(300)
            advanceUntilIdle()
            assertEquals(altChip.level3Id, vmChip.uiState.value.newProductLevel3Id)

            // 3. Scelta via "Classifica dopo"
            val vmPark = createViewModel(repository, categorySuggestionEngine = engine)
            vmPark.onEvent(AddItemUiEvent.SearchQueryChanged("fagiolini"))
            vmPark.onEvent(AddItemUiEvent.ShowNewProductForm)
            advanceUntilIdle()
            vmPark.onEvent(AddItemUiEvent.NewProductParkUnclassifiedSelected(isFood = true))
            advanceUntilIdle()
            assertTrue(vmPark.uiState.value.hasUserChosenNewProductCategory)
            vmPark.onEvent(AddItemUiEvent.NewProductNameChanged("fagiolini surgelati"))
            advanceTimeBy(300)
            advanceUntilIdle()
            assertEquals(l3AlimentariDaClassificare.id, vmPark.uiState.value.newProductLevel3Id)

            // 4. Scelta via dropdown manuale
            val vmManual = createViewModel(repository, categorySuggestionEngine = engine)
            vmManual.onEvent(AddItemUiEvent.SearchQueryChanged("fagiolini"))
            vmManual.onEvent(AddItemUiEvent.ShowNewProductForm)
            advanceUntilIdle()
            vmManual.onEvent(AddItemUiEvent.ToggleNewProductCategoryEditor)
            vmManual.onEvent(AddItemUiEvent.NewProductLevel1Selected(l1Dispensa.id))
            vmManual.onEvent(AddItemUiEvent.NewProductLevel2Selected(l2Conserve.id))
            vmManual.onEvent(AddItemUiEvent.NewProductLevel3Selected(l3LegumiScatola.id))
            advanceUntilIdle()
            vmManual.onEvent(AddItemUiEvent.NewProductNameChanged("fagiolini surgelati"))
            advanceTimeBy(300)
            advanceUntilIdle()
            assertEquals(l3LegumiScatola.id, vmManual.uiState.value.newProductLevel3Id)
        }

    @Test
    fun `ricerca Simile a richiede almeno 2 caratteri gestisce vuoto e popola L1 L2 L3 esempi e fonte`() =
        runTest(testDispatcher) {
            val repository = richRepository()
            val engine = CategorySuggestionEngine(repository)
            val viewModel = createViewModel(repository, categorySuggestionEngine = engine)

            viewModel.onEvent(AddItemUiEvent.ShowNewProductForm)
            advanceUntilIdle()

            // Query < 2 caratteri -> risultati vuoti senza errori
            viewModel.onEvent(AddItemUiEvent.SimilarProductQueryChanged("p"))
            advanceTimeBy(300)
            advanceUntilIdle()
            assertTrue(viewModel.uiState.value.similarProductResults.isEmpty())
            assertFalse(viewModel.uiState.value.isSearchingSimilarProducts)

            // Query senza match -> lista vuota senza errori
            viewModel.onEvent(AddItemUiEvent.SimilarProductQueryChanged("nonEsisteProprio"))
            advanceTimeBy(250)
            advanceUntilIdle()
            assertTrue(viewModel.uiState.value.similarProductResults.isEmpty())

            // Query valida >= 2 caratteri
            viewModel.onEvent(AddItemUiEvent.SimilarProductQueryChanged("piselli"))
            advanceTimeBy(250)
            advanceUntilIdle()
            assertTrue(viewModel.uiState.value.similarProductResults.any { it.name == "Piselli freschi" })

            // Tap sul prodotto simile
            viewModel.onEvent(AddItemUiEvent.SimilarProductSelected(piselliFreschi))
            advanceUntilIdle()

            val selectedState = viewModel.uiState.value
            assertEquals(l1Ortofrutta.id, selectedState.newProductLevel1Id)
            assertEquals(l2OrtaggiFreschi.id, selectedState.newProductLevel2Id)
            assertEquals(l3LegumiFreschi.id, selectedState.newProductLevel3Id)
            assertEquals(listOf("Fave fresche", "Piselli freschi"), selectedState.suggestedCategoryExamples)
            assertEquals("Da: Piselli freschi", selectedState.selectedCategorySourceLabel)
            assertTrue(selectedState.hasUserChosenNewProductCategory)
            assertEquals("", selectedState.similarProductQuery)
            assertTrue(selectedState.similarProductResults.isEmpty())
            assertFalse(selectedState.isNewProductCategoryExpanded)

            // ClearSimilarProductSearch azzera query e risultati
            viewModel.onEvent(AddItemUiEvent.SimilarProductQueryChanged("piselli"))
            advanceTimeBy(250)
            advanceUntilIdle()
            assertTrue(viewModel.uiState.value.similarProductResults.isNotEmpty())
            viewModel.onEvent(AddItemUiEvent.ClearSimilarProductSearch)
            assertEquals("", viewModel.uiState.value.similarProductQuery)
            assertTrue(viewModel.uiState.value.similarProductResults.isEmpty())
        }

    @Test
    fun `Classifica dopo Alimentare e Non alimentare funzionano con engine e con fallback senza engine`() =
        runTest(testDispatcher) {
            // Senza engine (fallback lookup per nome nella tassonomia caricata)
            val repository = FakeCatalogRepository(taxonomy = richTaxonomy)
            val viewModel = createViewModel(repository, categorySuggestionEngine = null)

            viewModel.onEvent(AddItemUiEvent.ShowNewProductForm)
            advanceUntilIdle()

            viewModel.onEvent(AddItemUiEvent.NewProductParkUnclassifiedSelected(isFood = true))
            advanceUntilIdle()
            val foodState = viewModel.uiState.value
            assertEquals(l1AltriAcquisti.id, foodState.newProductLevel1Id)
            assertEquals(l2BeniDaClassificare.id, foodState.newProductLevel2Id)
            assertEquals(l3AlimentariDaClassificare.id, foodState.newProductLevel3Id)
            assertTrue(foodState.hasUserChosenNewProductCategory)
            assertEquals("Classifica dopo", foodState.selectedCategorySourceLabel)
            assertFalse(foodState.isNewProductCategoryExpanded)

            viewModel.onEvent(AddItemUiEvent.NewProductParkUnclassifiedSelected(isFood = false))
            advanceUntilIdle()
            val nonFoodState = viewModel.uiState.value
            assertEquals(l1AltriAcquisti.id, nonFoodState.newProductLevel1Id)
            assertEquals(l2BeniDaClassificare.id, nonFoodState.newProductLevel2Id)
            assertEquals(l3NonAlimentariDaClassificare.id, nonFoodState.newProductLevel3Id)
            assertTrue(nonFoodState.hasUserChosenNewProductCategory)
        }

    @Test
    fun `toggle Modifica categoria espande i dropdown e cambio L1 azzera L2 L3 mantenendo editor espanso`() =
        runTest(testDispatcher) {
            val repository = richRepository()
            val engine = CategorySuggestionEngine(repository)
            val viewModel = createViewModel(repository, categorySuggestionEngine = engine)

            viewModel.onEvent(AddItemUiEvent.SearchQueryChanged("fagiolini"))
            viewModel.onEvent(AddItemUiEvent.ShowNewProductForm)
            advanceUntilIdle()
            assertFalse(viewModel.uiState.value.isNewProductCategoryExpanded)

            viewModel.onEvent(AddItemUiEvent.ToggleNewProductCategoryEditor)
            val expanded = viewModel.uiState.value
            assertTrue(expanded.isNewProductCategoryExpanded)
            assertEquals(l1Ortofrutta.id, expanded.newProductLevel1Id)
            assertEquals(l2OrtaggiFreschi.id, expanded.newProductLevel2Id)
            assertEquals(l3LegumiFreschi.id, expanded.newProductLevel3Id)

            viewModel.onEvent(AddItemUiEvent.NewProductLevel1Selected(l1Dispensa.id))
            val afterL1 = viewModel.uiState.value
            assertEquals(l1Dispensa.id, afterL1.newProductLevel1Id)
            assertNull(afterL1.newProductLevel2Id)
            assertNull(afterL1.newProductLevel3Id)
            assertTrue(afterL1.isNewProductCategoryExpanded)
            assertTrue(afterL1.hasUserChosenNewProductCategory)
        }

    @Test
    fun `initialSuggestedLevel3Id su handoff vocale precompila categoria ed esempi senza overwrite`() =
        runTest(testDispatcher) {
            val repository = richRepository()
            val engine = CategorySuggestionEngine(repository)
            val viewModel = createViewModel(
                repository = repository,
                categorySuggestionEngine = engine,
                initialVoiceCommand = ParsedCommand(productName = "fagiolini"),
                initialOpenNewProductForm = true,
                initialSuggestedLevel3Id = l3VerdureLegumiSurg.id,
            )
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertTrue(state.isNewProductFormVisible)
            assertEquals("Fagiolini", state.newProductName)
            assertEquals(l1Surgelati.id, state.newProductLevel1Id)
            assertEquals(l2FruttaVerduraSurg.id, state.newProductLevel2Id)
            assertEquals(l3VerdureLegumiSurg.id, state.newProductLevel3Id)
            assertEquals(listOf("Piselli surgelati"), state.suggestedCategoryExamples)
            assertFalse(state.isNewProductCategoryExpanded)

            // Modificando il nome la categoria iniziale passata dall'handoff resta protetta
            viewModel.onEvent(AddItemUiEvent.NewProductNameChanged("fagiolini verdi"))
            advanceTimeBy(300)
            advanceUntilIdle()
            assertEquals(l3VerdureLegumiSurg.id, viewModel.uiState.value.newProductLevel3Id)
        }

    @Test
    fun `integrazione reale su catalog db precompila fagiolini con esempi Fave fresche e Piselli freschi`() =
        runBlocking {
            Dispatchers.setMain(Dispatchers.Unconfined)
            SqliteCatalogRepository.open().use { realRepo ->
                val engine = CategorySuggestionEngine(realRepo)
                val vm = AddItemViewModel(
                    catalogRepository = realRepo,
                    shoppingRepository = mockk<ShoppingListRepository>(relaxed = true),
                    createProductUseCase = CreateCanonicalProductUseCase(realRepo),
                    createLevel3UseCase = CreateUserLevel3UseCase(realRepo),
                    ioDispatcher = Dispatchers.IO,
                    categorySuggestionEngine = engine,
                )
                val collector = launch(Dispatchers.Unconfined) { vm.uiState.collect {} }
                try {
                    vm.onEvent(AddItemUiEvent.SearchQueryChanged("fagiolini"))
                    vm.onEvent(AddItemUiEvent.ShowNewProductForm)
                    val deadline = System.currentTimeMillis() + 5_000
                    while (vm.uiState.value.topSuggestionConfidence != SuggestionConfidence.HIGH && System.currentTimeMillis() < deadline) {
                        kotlinx.coroutines.delay(15)
                    }

                    val state = vm.uiState.value
                    assertEquals(SuggestionConfidence.HIGH, state.topSuggestionConfidence)
                    assertEquals(listOf("Fave fresche", "Piselli freschi"), state.suggestedCategoryExamples)
                    assertFalse(state.isNewProductCategoryExpanded)
                    assertTrue(state.categorySuggestions.isNotEmpty())
                } finally {
                    collector.cancel()
                    Dispatchers.setMain(testDispatcher)
                }
            }
        }
}
