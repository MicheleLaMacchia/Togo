package it.togo.app.domain.voice

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import it.togo.app.domain.category.CategorySuggestionEngine
import it.togo.app.domain.model.CategorySuggestionResult
import it.togo.app.domain.usecase.CreateProductResult
import it.togo.app.domain.model.CategorySuggestion
import it.togo.app.domain.model.SuggestionConfidence
import it.togo.app.domain.model.SuggestionReason
import it.togo.app.domain.usecase.CreateCanonicalProductUseCase
import it.togo.app.domain.model.CanonicalProduct
import it.togo.app.domain.model.CatalogCategoryResult
import it.togo.app.domain.model.RenameUserAttributeResult
import it.togo.app.domain.model.ShoppingItem
import it.togo.app.domain.model.StandardUnit
import it.togo.app.domain.model.TaxonomyLevel
import it.togo.app.domain.model.UserAttribute
import it.togo.app.domain.model.UserAttributeType
import it.togo.app.domain.parser.VoiceCommandParser
import it.togo.app.domain.repository.CatalogRepository
import it.togo.app.domain.repository.ShoppingListRepository
import it.togo.app.domain.repository.UserAttributeRepository
import it.togo.app.domain.usecase.DuplicateOutcomeAction
import it.togo.app.domain.usecase.ResolveShoppingItemDuplicateUseCase
import it.togo.app.domain.usecase.ResolveVoiceProductUseCase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceDialogEngineTest {
    @Test
    fun `indizio simile e parcheggio richiedono conferma prima della creazione`() = runTest {
        val suggestion = CategorySuggestion(
            1, "Ortofrutta", 2, "Ortaggi freschi", 3, "Legumi freschi",
            SuggestionConfidence.HIGH, 0.9, SuggestionReason.SEMANTIC_LEXICON,
        )
        val similar = CanonicalProduct(
            7, "Piselli freschi", 3, level1Id = 1, level1Name = "Ortofrutta",
            level2Id = 2, level2Name = "Ortaggi freschi", level3Name = "Legumi freschi",
        )
        val created = CanonicalProduct(8, "Fagiolini", 454, isUserDefined = true)
        val catalog = mockk<CatalogRepository>()
        every { catalog.search("piselli freschi") } returns flowOf(listOf(similar))
        every { catalog.getTaxonomy() } returns flowOf(
            listOf(TaxonomyLevel.Level3(454, "Alimentari da classificare", 1, 2)),
        )
        val suggestions = mockk<CategorySuggestionEngine>()
        coEvery { suggestions.suggest("Fagiolini", "surgelati") } returns
            CategorySuggestionResult("Fagiolini", listOf(suggestion), SuggestionConfidence.HIGH)
        coEvery { suggestions.searchSimilarProducts("piselli freschi", any()) } returns listOf(similar)
        coEvery { suggestions.suggestFromProduct(similar) } returns suggestion
        coEvery { suggestions.resolveUnclassifiedSuggestion(true) } returns suggestion.copy(level3Id = 454)
        val creator = mockk<CreateCanonicalProductUseCase>()
        coEvery { creator("Fagiolini", 454) } returns CreateProductResult.Created(created)
        val shopping = FakeShoppingRepo(mutableListOf())
        val engine = VoiceDialogEngine(
            VoiceCommandParser(), ResolveVoiceProductUseCase(catalog),
            ResolveShoppingItemDuplicateUseCase(shopping, FakeAttrRepo()),
            categorySuggestionEngine = suggestions, createCanonicalProductUseCase = creator,
        )
        val initial = VoiceDialogSnapshot(step = VoiceDialogStep.CategorizingNewProduct("Fagiolini", emptyList(), awaitingHint = true))
        val hinted = engine.onUtterance(initial, "no, surgelati")
        assertEquals(suggestion, (hinted.step as VoiceDialogStep.CategorizingNewProduct).activeSuggestion)
        val inherited = engine.onUtterance(initial, "simile ai piselli freschi")
        assertEquals(3L, (inherited.step as VoiceDialogStep.CategorizingNewProduct).activeSuggestion?.level3Id)
        coVerify(exactly = 0) { creator(any(), any(), any()) }
        val parked = engine.onUtterance(initial, "da classificare")
        assertEquals(created.id, parked.selectedProduct?.id)
        coVerify(exactly = 1) { creator("Fagiolini", 454) }
        assertTrue(shopping.items.isEmpty())
    }

    @Test
    fun `nome completo mantiene la preposizione nella ricerca vocale`() = runTest {
        val product = CanonicalProduct(id = 801L, name = "Latte di Soia", level3Id = 40L)
        val other = CanonicalProduct(id = 802L, name = "Latte", level3Id = 20L)
        val (engine, _, _) = createEngine(catalog = listOf(product, other))
        val result = engine.onUtterance(engine.startSession(), "aggiungi latte di soia")
        assertEquals(product.id, result.selectedProduct?.id)
    }

    private val pizzaSurgelata = CanonicalProduct(
        id = 101L,
        name = "Pizza Surgelata",
        level3Id = 10L,
        level3Name = "Pizze e focacce",
    )
    private val basePizza = CanonicalProduct(
        id = 102L,
        name = "Base per pizza",
        level3Id = 10L,
        level3Name = "Pizze e focacce",
    )
    private val preparatoPizza = CanonicalProduct(
        id = 103L,
        name = "Preparato per pizza",
        level3Id = 11L,
        level3Name = "Preparati per pane, pizza e dolci",
    )
    private val latteFresco = CanonicalProduct(
        id = 201L,
        name = "Latte Fresco",
        level3Id = 20L,
        level3Name = "Latte",
    )
    private val mele = CanonicalProduct(
        id = 301L,
        name = "Mele",
        level3Id = 30L,
        level3Name = "Frutta fresca",
    )

    private fun createEngine(
        catalog: List<CanonicalProduct> = listOf(pizzaSurgelata, basePizza, preparatoPizza, latteFresco, mele),
        activeList: MutableList<ShoppingItem> = mutableListOf(),
    ): Triple<VoiceDialogEngine, FakeShoppingRepo, FakeAttrRepo> {
        val catalogRepo = FakeCatalogRepo(catalog)
        val shoppingRepo = FakeShoppingRepo(activeList)
        val attrRepo = FakeAttrRepo()
        val cmdParser = VoiceCommandParser()
        val resolveDuplicate = ResolveShoppingItemDuplicateUseCase(shoppingRepo, attrRepo)
        val engine = VoiceDialogEngine(
            commandParser = cmdParser,
            resolveVoiceProductUseCase = ResolveVoiceProductUseCase(catalogRepo),
            resolveDuplicateUseCase = resolveDuplicate,
        )
        return Triple(engine, shoppingRepo, attrRepo)
    }

    @Test
    fun `flusso completo aggiungi la pizza con disambiguazione due default PIECE buitoni salta conferma si salva e dice Aggiunto`() = runTest {
        val (engine, shoppingRepo, attrRepo) = createEngine()

        var state = engine.startSession()
        assertEquals(VoiceDialogStep.ListeningInitial, state.step)
        assertTrue(state.shouldListenNext)

        state = engine.onUtterance(state, "aggiungi la pizza")
        assertTrue(state.step is VoiceDialogStep.Disambiguating)
        val disambig = state.step as VoiceDialogStep.Disambiguating
        assertEquals(3, disambig.candidates.size)
        assertTrue(state.promptToSpeak!!.contains("uno, Pizza Surgelata"))
        assertTrue(state.shouldListenNext)

        state = engine.onUtterance(state, "la prima")
        assertTrue(state.step is VoiceDialogStep.AskingQuantity)
        assertEquals(pizzaSurgelata, state.selectedProduct)

        state = engine.onUtterance(state, "due")
        assertEquals(VoiceDialogStep.AskingBrand, state.step)
        assertEquals(2.0, state.quantity, 0.001)
        assertEquals(StandardUnit.PIECE, state.unit)

        state = engine.onUtterance(state, "Buitoni")
        assertEquals(VoiceDialogStep.AskingVariant, state.step)
        assertEquals("Buitoni", state.brand)

        // "salta" su variante -> "Pizza Surgelata" ha già conservazione nel nome -> va subito a ConfirmingSummary!
        state = engine.onUtterance(state, "salta")
        assertEquals(VoiceDialogStep.ConfirmingSummary, state.step)
        assertEquals(
            "Confermi di aggiungere Pizza Surgelata, 2 pezzi, Buitoni?",
            state.promptToSpeak,
        )
        assertTrue(state.shouldListenNext)

        state = engine.onUtterance(state, "sì")
        assertTrue(state.step is VoiceDialogStep.CompletedSaved)
        val saved = state.step as VoiceDialogStep.CompletedSaved
        assertEquals(DuplicateOutcomeAction.INSERTED, saved.action)
        assertEquals("Aggiunto.", state.promptToSpeak)
        assertFalse(state.shouldListenNext)
        assertEquals(1, shoppingRepo.items.size)
        assertEquals(2.0, shoppingRepo.items.single().quantity, 0.001)
        assertEquals(StandardUnit.PIECE, shoppingRepo.items.single().unit)
        assertEquals("Buitoni", shoppingRepo.items.single().brand)
        assertTrue(attrRepo.remembered.contains(UserAttributeType.BRAND to "Buitoni"))
    }

    @Test
    fun `conferma finale risposta no annulla e chiude senza salvare`() = runTest {
        val (engine, shoppingRepo, _) = createEngine()

        var state = engine.startSession()
        state = engine.onUtterance(
            state,
            "aggiungi 2 litri di latte fresco granarolo",
            knownBrands = listOf("Granarolo"),
        )
        assertEquals(VoiceDialogStep.ConfirmingSummary, state.step)
        assertEquals(
            "Confermi di aggiungere Latte Fresco, 2 litri, Granarolo?",
            state.promptToSpeak,
        )

        state = engine.onUtterance(state, "no")
        assertEquals(VoiceDialogStep.Cancelled, state.step)
        assertNull(state.promptToSpeak)
        assertFalse(state.shouldListenNext)
        assertTrue(shoppingRepo.items.isEmpty())
    }

    @Test
    fun `comando basta chiude subito i campi facoltativi andando alla conferma`() = runTest {
        val (engine, _, _) = createEngine()

        var state = engine.startSession()
        state = engine.onUtterance(state, "mele")
        assertTrue(state.step is VoiceDialogStep.AskingQuantity)

        state = engine.onUtterance(state, "due")
        assertEquals(VoiceDialogStep.AskingBrand, state.step)

        state = engine.onUtterance(state, "basta")
        assertEquals(VoiceDialogStep.ConfirmingSummary, state.step)
        assertEquals("Confermi di aggiungere Mele, 2 pezzi?", state.promptToSpeak)
    }

    @Test
    fun `prodotto sconosciuto chiede categoria e consente apertura manuale esplicita`() = runTest {
        val (engine, shoppingRepo, _) = createEngine()
        var state = engine.onUtterance(engine.startSession(), "aggiungi 2 pacchi di burrata al tartufo")
        val category = state.step as VoiceDialogStep.CategorizingNewProduct
        assertEquals("Burrata al tartufo", category.productName)
        assertTrue(category.awaitingHint)
        assertEquals(2.0, state.initialCommand?.quantity!!, 0.001)
        assertEquals(StandardUnit.PACK, state.initialCommand?.unit)
        assertTrue(state.shouldListenNext)
        state = engine.onUtterance(state, "a mano")
        val handoff = state.step as VoiceDialogStep.HandoffManualNewProduct
        assertEquals(category.productName, handoff.prefillName)
        assertEquals(2.0, handoff.prefillCommand.quantity!!, 0.001)
        assertFalse(state.shouldListenNext)
        assertTrue(shoppingRepo.items.isEmpty())
    }

    @Test
    fun `proposte alternative conferma e riuso duplicato nel catalogo`() = runTest {
        val existing = CanonicalProduct(99L, "Burrata", 10L)
        val catalog = FakeCatalogRepo(listOf(existing))
        val shopping = FakeShoppingRepo(mutableListOf())
        val engine = VoiceDialogEngine(
            commandParser = VoiceCommandParser(),
            resolveVoiceProductUseCase = ResolveVoiceProductUseCase(catalog),
            resolveDuplicateUseCase = ResolveShoppingItemDuplicateUseCase(shopping, FakeAttrRepo()),
            createCanonicalProductUseCase = CreateCanonicalProductUseCase(catalog),
        )
        val first = CategorySuggestion(1L, "Latte", 2L, "Formaggi", 10L, "Mozzarella",
            SuggestionConfidence.HIGH, 0.9, SuggestionReason.SEMANTIC_LEXICON)
        val second = first.copy(level3Id = 11L, level3Name = "Altri formaggi")
        var state = VoiceDialogSnapshot(
            step = VoiceDialogStep.CategorizingNewProduct("Burrata", listOf(first, second)),
        )
        state = engine.onUtterance(state, "altra")
        assertEquals(second, (state.step as VoiceDialogStep.CategorizingNewProduct).activeSuggestion)
        state = engine.onUtterance(state, "altra")
        assertTrue((state.step as VoiceDialogStep.CategorizingNewProduct).awaitingHint)
        state = engine.onUtterance(state, "annulla")
        assertEquals(VoiceDialogStep.Cancelled, state.step)
        val initial = VoiceDialogSnapshot(step = VoiceDialogStep.CategorizingNewProduct("Burrata", listOf(first)))
        val handoff = engine.onUtterance(initial, "a mano").step as VoiceDialogStep.HandoffManualNewProduct
        assertEquals(10L, handoff.suggestedLevel3Id)
        state = engine.onUtterance(initial, "si")
        assertEquals(existing.id, state.selectedProduct?.id)
        assertTrue(state.step is VoiceDialogStep.AskingQuantity)
        assertTrue(shopping.items.isEmpty())
    }

    @Test
    fun `categoria senza proposta non crea su conferma e si ferma dopo due retry`() = runTest {
        val (engine, shoppingRepo, _) = createEngine()
        var state = engine.onUtterance(engine.startSession(), "aggiungi burrata al tartufo")
        repeat(3) { state = engine.onUtterance(state, "si") }
        assertTrue(state.step is VoiceDialogStep.RetryPaused)
        assertFalse(state.shouldListenNext)
        assertTrue(shoppingRepo.items.isEmpty())
    }

    @Test
    fun `duplicato attivo compatibile chiede somma in un solo passo opzione A e aggiorna lista`() = runTest {
        val existing = ShoppingItem(
            id = "dup-1",
            productId = 101L,
            quantity = 1.0,
            unit = StandardUnit.PIECE,
            productName = "Pizza Surgelata",
        )
        val (engine, shoppingRepo, _) = createEngine(activeList = mutableListOf(existing))

        var state = engine.startSession()
        state = engine.onUtterance(
            state,
            "aggiungi 2 pizza surgelata buitoni",
            knownBrands = listOf("Buitoni"),
        )
        state = engine.onUtterance(state, "salta") // salta variante

        assertTrue(state.step is VoiceDialogStep.ResolvingDuplicate)
        val dupStep = state.step as VoiceDialogStep.ResolvingDuplicate
        assertTrue(dupStep.canSum)
        assertTrue(state.promptToSpeak!!.contains("già in lista con 1 pezzo"))
        assertTrue(state.promptToSpeak!!.contains("sommare 2 pezzi"))

        state = engine.onUtterance(state, "somma")
        assertTrue(state.step is VoiceDialogStep.CompletedSaved)
        assertEquals(DuplicateOutcomeAction.SUMMED, (state.step as VoiceDialogStep.CompletedSaved).action)
        assertEquals("Aggiornato.", state.promptToSpeak)
        assertEquals(1, shoppingRepo.items.size)
        assertEquals(3.0, shoppingRepo.items.single().quantity, 0.001)
    }

    @Test
    fun `duplicato attivo incompatibile omette somma ma supporta separazione o annullamento`() = runTest {
        val existing = ShoppingItem(
            id = "dup-2",
            productId = 201L,
            quantity = 1.0,
            unit = StandardUnit.LITER,
            productName = "Latte Fresco",
        )
        val (engine, shoppingRepo, _) = createEngine(activeList = mutableListOf(existing))

        var state = engine.startSession()
        state = engine.onUtterance(
            state,
            "aggiungi 2 latte fresco granarolo",
            knownBrands = listOf("Granarolo"),
        )
        assertTrue(state.step is VoiceDialogStep.ResolvingDuplicate)
        val dupStep = state.step as VoiceDialogStep.ResolvingDuplicate
        assertFalse(dupStep.canSum)
        assertFalse(state.promptToSpeak!!.contains("sommare"))

        // Dire "somma" su unità incompatibili non corrompe la lista e fa retry
        state = engine.onUtterance(state, "somma")
        assertTrue(state.step is VoiceDialogStep.ResolvingDuplicate)
        assertEquals(1, state.retryCountInCurrentStep)
        assertTrue(state.promptToSpeak!!.contains("Non posso sommare"))

        state = engine.onUtterance(state, "aggiungilo a parte")
        assertTrue(state.step is VoiceDialogStep.CompletedSaved)
        assertEquals("Aggiunto.", state.promptToSpeak)
        assertEquals(2, shoppingRepo.items.size)
    }

    @Test
    fun `massimo due retry falliti mettono in pausa sui controlli touch senza auto salvataggio`() = runTest {
        val (engine, shoppingRepo, _) = createEngine()

        var state = engine.startSession()
        state = engine.onUtterance(state, "mele")
        assertTrue(state.step is VoiceDialogStep.AskingQuantity)

        // Tentativo fallito 1 (retry 1)
        state = engine.onRecognitionFailure(state, VoiceRecognitionResult.NoSpeech)
        assertTrue(state.step is VoiceDialogStep.AskingQuantity)
        assertEquals(1, state.retryCountInCurrentStep)
        assertTrue(state.shouldListenNext)

        // Tentativo fallito 2 (retry 2)
        state = engine.onRecognitionFailure(state, VoiceRecognitionResult.NoSpeech)
        assertTrue(state.step is VoiceDialogStep.AskingQuantity)
        assertEquals(2, state.retryCountInCurrentStep)
        assertTrue(state.shouldListenNext)

        // Terzo fallimento -> pausa su touch controls
        state = engine.onRecognitionFailure(state, VoiceRecognitionResult.NoSpeech)
        assertTrue(state.step is VoiceDialogStep.RetryPaused)
        assertFalse(state.shouldListenNext)
        assertTrue(shoppingRepo.items.isEmpty())

        // L'utente può saltare da pausa o riprovare
        state = engine.skipCurrentStep(state)
        assertEquals(VoiceDialogStep.AskingBrand, state.step)
        assertEquals(0.0, state.quantity, 0.001)
    }

    @Test
    fun `controlli touch disambiguazione con piu di 3 candidati e retryPausedStep`() = runTest {
        val manyPizzas = (1..6).map { i ->
            CanonicalProduct(id = i.toLong(), name = "Pizza Tipo $i", level3Id = 10L, level3Name = "Pizze e focacce")
        }
        val (engine, _, _) = createEngine(catalog = manyPizzas)

        var state = engine.startSession()
        state = engine.onUtterance(state, "pizza")
        val disambig = state.step as VoiceDialogStep.Disambiguating
        // Schermo mostra max 5, TTS pronuncia max 3
        assertEquals(5, disambig.candidates.size)
        assertTrue(state.promptToSpeak!!.contains("tre, Pizza Tipo 3"))
        assertFalse(state.promptToSpeak!!.contains("Pizza Tipo 4"))

        // Tap sul 4° candidato
        state = engine.selectCandidate(state, disambig.candidates[3])
        assertEquals(4L, state.selectedProduct?.id)
        assertTrue(state.step is VoiceDialogStep.AskingQuantity)
    }

    private class FakeCatalogRepo(
        private val products: List<CanonicalProduct>,
    ) : CatalogRepository {
        override fun search(query: String): Flow<List<CanonicalProduct>> {
            val q = query.trim().lowercase()
            return flowOf(products.filter { it.name.lowercase().contains(q) })
        }

        override fun searchCategories(query: String): Flow<List<CatalogCategoryResult>> = flowOf(emptyList())
        override suspend fun getById(id: Long): CanonicalProduct? = products.firstOrNull { it.id == id }
        override fun getTaxonomy(): Flow<List<TaxonomyLevel>> = flowOf(emptyList())
        override suspend fun getByLevel3(level3Id: Long): List<CanonicalProduct> =
            products.filter { it.level3Id == level3Id }
    }

    private class FakeShoppingRepo(
        val items: MutableList<ShoppingItem>,
    ) : ShoppingListRepository {
        override fun getAllItems(): Flow<List<ShoppingItem>> = flowOf(items)
        override fun getActiveItems(): Flow<List<ShoppingItem>> = flowOf(items.filter { !it.isChecked })
        override fun getCheckedItems(): Flow<List<ShoppingItem>> = flowOf(items.filter { it.isChecked })
        override suspend fun insert(item: ShoppingItem) { items += item }
        override suspend fun update(item: ShoppingItem) {
            val idx = items.indexOfFirst { it.id == item.id }
            if (idx >= 0) items[idx] = item
        }

        override suspend fun delete(itemId: String) { items.removeAll { it.id == itemId } }
        override suspend fun getByProductId(productId: Long): ShoppingItem? =
            items.firstOrNull { it.productId == productId && !it.isChecked }

        override suspend fun checkout(checkedItemIds: List<String>): Boolean = true
    }

    private class FakeAttrRepo : UserAttributeRepository {
        val remembered = mutableListOf<Pair<UserAttributeType, String>>()
        override fun observe(type: UserAttributeType): Flow<List<UserAttribute>> = flowOf(emptyList())
        override suspend fun remember(type: UserAttributeType, rawValue: String) {
            remembered += type to rawValue
        }

        override suspend fun rename(id: Long, type: UserAttributeType, rawValue: String): RenameUserAttributeResult =
            RenameUserAttributeResult.Invalid

        override suspend fun delete(id: Long): Boolean = false
    }
}
