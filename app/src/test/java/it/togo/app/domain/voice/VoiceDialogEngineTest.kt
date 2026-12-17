package it.togo.app.domain.voice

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
    fun `prodotto non in catalogo porta subito a HandoffManualNewProduct con prefill estratto`() = runTest {
        val (engine, shoppingRepo, _) = createEngine()

        var state = engine.startSession()
        state = engine.onUtterance(state, "aggiungi 2 pacchi di burrata al tartufo")

        assertTrue(state.step is VoiceDialogStep.HandoffManualNewProduct)
        val handoff = state.step as VoiceDialogStep.HandoffManualNewProduct
        assertEquals("Burrata al tartufo", handoff.prefillName)
        assertEquals(2.0, handoff.prefillCommand.quantity!!, 0.001)
        assertEquals(StandardUnit.PACK, handoff.prefillCommand.unit)
        assertTrue(state.promptToSpeak!!.contains("Non ho trovato"))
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
