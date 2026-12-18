package it.togo.app.domain.voice

import it.togo.app.domain.model.CanonicalProduct
import it.togo.app.domain.model.CatalogCategoryResult
import it.togo.app.domain.model.ResolutionOption
import it.togo.app.domain.model.ShoppingItem
import it.togo.app.domain.model.StandardUnit
import it.togo.app.domain.model.TaxonomyLevel
import it.togo.app.domain.parser.VoiceCommandParser
import it.togo.app.domain.repository.CatalogRepository
import it.togo.app.domain.repository.ShoppingListRepository
import it.togo.app.domain.usecase.ResolveShoppingItemDuplicateUseCase
import it.togo.app.domain.usecase.ResolveVoiceProductUseCase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceDialogEngineImprovementsTest {

    private val appleProduct = CanonicalProduct(
        id = 1L,
        name = "Mele",
        level3Id = 10L,
        compatibleUnits = listOf(StandardUnit.KILOGRAM, StandardUnit.PIECE, StandardUnit.PACKAGE),
    )
    private val appleRedProduct = CanonicalProduct(
        id = 2L,
        name = "Mele rosse",
        level3Id = 10L,
        compatibleUnits = listOf(StandardUnit.KILOGRAM, StandardUnit.PIECE),
    )

    private fun buildEngine(
        products: List<CanonicalProduct> = listOf(appleProduct, appleRedProduct),
        items: MutableList<ShoppingItem> = mutableListOf(),
    ): VoiceDialogEngine {
        val catalogRepo = object : CatalogRepository {
            override fun search(query: String): Flow<List<CanonicalProduct>> =
                flowOf(products.filter { it.name.contains(query.trim(), ignoreCase = true) })

            override fun searchCategories(query: String): Flow<List<CatalogCategoryResult>> = flowOf(emptyList())
            override suspend fun getById(id: Long): CanonicalProduct? = products.firstOrNull { it.id == id }
            override fun getTaxonomy(): Flow<List<TaxonomyLevel>> = flowOf(emptyList())
        }
        val shoppingRepo = object : ShoppingListRepository {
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

            override suspend fun getAnyByProductId(productId: Long): ShoppingItem? =
                items.firstOrNull { it.productId == productId }

            override suspend fun checkout(checkedItemIds: List<String>): Boolean = true
        }
        val parser = VoiceCommandParser()
        return VoiceDialogEngine(
            commandParser = parser,
            resolveVoiceProductUseCase = ResolveVoiceProductUseCase(catalogRepo),
            resolveDuplicateUseCase = ResolveShoppingItemDuplicateUseCase(shoppingRepo),
        )
    }

    @Test
    fun `nuovo su disambiguazione chiede categoria prima della creazione`() = runBlocking {
        val engine = buildEngine()
        val s0 = engine.startSession()
        val s1 = engine.onUtterance(s0, "mele")
        assertTrue(s1.step is VoiceDialogStep.Disambiguating)

        val s2 = engine.onUtterance(s1, "nuovo")
        assertTrue(s2.step is VoiceDialogStep.CategorizingNewProduct)
        assertTrue(!s2.promptToSpeak.isNullOrBlank())
        assertTrue(s2.promptToSpeak!!.contains("classificare", ignoreCase = true))
    }

    @Test
    fun `ripeti mantiene lo step corrente su conferma e duplicato`() = runBlocking {
        val existing = ShoppingItem(
            id = "e1",
            productId = 1L,
            quantity = 2.0,
            unit = StandardUnit.PIECE,
            isChecked = false,
        )
        val engine = buildEngine(
            products = listOf(appleProduct),
            items = mutableListOf(existing),
        )
        val s1 = engine.onUtterance(engine.startSession(), "3 mele")
        assertTrue(s1.step is VoiceDialogStep.AskingBrand)

        // Salta marca, variante, condizione per arrivare al duplicato
        val s2 = engine.skipCurrentStep(s1)
        val s3 = engine.skipCurrentStep(s2)
        val s4 = engine.skipCurrentStep(s3)
        assertTrue(s4.step is VoiceDialogStep.ResolvingDuplicate)

        val sRepeatDup = engine.onUtterance(s4, "ripeti")
        assertTrue(sRepeatDup.step is VoiceDialogStep.ResolvingDuplicate)
        assertEquals(s4.promptToSpeak, sRepeatDup.promptToSpeak)

        // Su nuovo flusso senza duplicato, verificare ripeti in ConfirmingSummary
        val cleanEngine = buildEngine(products = listOf(appleProduct))
        val c1 = cleanEngine.onUtterance(cleanEngine.startSession(), "3 mele")
        val c2 = cleanEngine.skipCurrentStep(c1)
        val c3 = cleanEngine.skipCurrentStep(c2)
        val c4 = cleanEngine.skipCurrentStep(c3)
        assertEquals(VoiceDialogStep.ConfirmingSummary, c4.step)

        val cRepeatConfirm = cleanEngine.onUtterance(c4, "non ho sentito")
        assertEquals(VoiceDialogStep.ConfirmingSummary, cRepeatConfirm.step)
        assertEquals(c4.promptToSpeak, cRepeatConfirm.promptToSpeak)
    }

    @Test
    fun `turno 1 con unita incompatibile informa l utente prima di chiedere quantita`() = runBlocking {
        val engine = buildEngine(products = listOf(appleProduct))
        val s1 = engine.onUtterance(engine.startSession(), "2 litri di mele")
        assertTrue(s1.step is VoiceDialogStep.AskingQuantity)
        assertTrue(s1.promptToSpeak!!.contains("litr", ignoreCase = true) || s1.promptToSpeak!!.contains("quant", ignoreCase = true))
    }

    @Test
    fun `duplicato nella sezione Presi viene rilevato nel flusso vocale`() = runBlocking {
        val checkedItem = ShoppingItem(
            id = "checked-1",
            productId = 1L,
            quantity = 1.0,
            unit = StandardUnit.PACKAGE,
            isChecked = true,
        )
        val engine = buildEngine(
            products = listOf(appleProduct),
            items = mutableListOf(checkedItem),
        )
        val s1 = engine.onUtterance(engine.startSession(), "2 confezioni di mele")
        val s2 = engine.skipCurrentStep(s1)
        val s3 = engine.skipCurrentStep(s2)
        val s4 = engine.skipCurrentStep(s3)

        assertTrue(s4.step is VoiceDialogStep.ResolvingDuplicate)
        assertEquals("checked-1", (s4.step as VoiceDialogStep.ResolvingDuplicate).existingItem.id)
    }
}
