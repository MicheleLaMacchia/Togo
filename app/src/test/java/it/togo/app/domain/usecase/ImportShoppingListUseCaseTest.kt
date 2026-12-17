package it.togo.app.domain.usecase

import it.togo.app.domain.model.AttributeSuggestions
import it.togo.app.domain.model.CanonicalProduct
import it.togo.app.domain.model.ActionItem
import it.togo.app.domain.model.ActionScope
import it.togo.app.domain.model.ActionUrgency
import it.togo.app.domain.model.ProductAttribute
import it.togo.app.domain.model.RenameUserAttributeResult
import it.togo.app.domain.model.ShoppingItem
import it.togo.app.domain.model.StandardUnit
import it.togo.app.domain.model.TaxonomyLevel
import it.togo.app.domain.model.UserAttribute
import it.togo.app.domain.model.UserAttributeType
import it.togo.app.domain.repository.CatalogRepository
import it.togo.app.domain.repository.ShoppingListRepository
import it.togo.app.domain.repository.UserAttributeRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImportShoppingListUseCaseTest {

    private val level1 = TaxonomyLevel.Level1(id = 1, name = "PASTA, RISO E CEREALI", sortOrder = 1)
    private val level2 = TaxonomyLevel.Level2(
        id = 10,
        name = "PASTA SECCA",
        sortOrder = 1,
        level1Id = level1.id,
    )
    private val level3 = TaxonomyLevel.Level3(
        id = 100,
        name = "SPAGHETTI",
        sortOrder = 1,
        level2Id = level2.id,
    )

    private val spaghetti = CanonicalProduct(
        id = 1,
        name = "Spaghetti",
        level3Id = level3.id,
    )

    private val textWithSpaghetti = """
        [PASTA, RISO E CEREALI]
        + PASTA SECCA
        - SPAGHETTI
          Spaghetti Barilla integrale 2 pz
    """.trimIndent()

    private fun createUseCase(
        catalog: FakeCatalogRepository? = null,
        shopping: FakeShoppingListRepository? = null,
        attributes: FakeUserAttributeRepository? = null,
    ) = ImportShoppingListUseCase(
        catalog ?: FakeCatalogRepository(),
        shopping ?: FakeShoppingListRepository(),
        attributes ?: FakeUserAttributeRepository(),
    )

    @Test
    fun `preview risolve prodotto esistente e marca e variante`() = runTest {
        val catalog = FakeCatalogRepository(
            initialProducts = listOf(spaghetti),
        )
        val useCase = createUseCase(catalog = catalog)

        val result = useCase.preview(textWithSpaghetti)

        assertTrue(result is ImportPreviewResult.Ready)
        val plan = (result as ImportPreviewResult.Ready).plan
        assertEquals(1, plan.productCount)
        assertEquals(0, plan.newProductCount)
        assertEquals(0, plan.newLevel3Count)
        assertEquals(spaghetti.id, plan.items.single().productId)
        assertEquals("Barilla", plan.items.single().brand)
        assertEquals("Integrale", plan.items.single().variant)
        assertEquals(StandardUnit.PIECE, plan.items.single().unit)
    }

    @Test
    fun `importa un blocco solo da fare senza creare prodotti o categorie`() = runTest {
        val catalog = FakeCatalogRepository()
        val shopping = FakeShoppingListRepository()
        val text = """
            [DA FARE]
            + CASA
            - URGENTE
              Chiamare il medico
        """.trimIndent()
        val useCase = createUseCase(catalog = catalog, shopping = shopping)

        val preview = useCase.preview(text) as ImportPreviewResult.Ready

        assertEquals(0, preview.plan.productCount)
        assertEquals(1, preview.plan.actionCount)
        assertTrue(preview.plan.items.isEmpty())
        assertEquals("Chiamare il medico", preview.plan.actions.single().text)
        assertEquals(ActionScope.CASA, preview.plan.actions.single().scope)
        assertEquals(ActionUrgency.URGENTE, preview.plan.actions.single().urgency)

        val result = useCase.execute(preview.plan) as ImportExecutionResult.Success

        assertEquals(0, result.imported)
        assertEquals(1, result.importedActions)
        assertEquals(0, result.createdProducts)
        assertEquals(0, result.createdCategories)
        assertTrue(catalog.products.isEmpty())
        assertEquals(1, catalog.level3s.size)
        assertTrue(shopping.items.isEmpty())
        assertEquals(preview.plan.actions, shopping.actions)
    }

    @Test
    fun `ambito omesso viene impostato ad altro`() = runTest {
        val text = """
            [DA FARE]
            - URGENTE
              Chiamare il medico
        """.trimIndent()

        val result = createUseCase().preview(text)

        assertTrue(result is ImportPreviewResult.Ready)
        val action = (result as ImportPreviewResult.Ready).plan.actions.single()
        assertEquals(ActionScope.ALTRO, action.scope)
    }

    @Test
    fun `urgenza omessa restituisce il messaggio di validazione richiesto`() = runTest {
        val text = """
            [DA FARE]
            + CASA
              Chiamare il medico
        """.trimIndent()

        val result = createUseCase().preview(text)

        assertTrue(result is ImportPreviewResult.Error)
        assertEquals(
            "Riga 3: Urgenza non valida: usa Urgente, A tempo perso o Eccezionale.",
            (result as ImportPreviewResult.Error).message,
        )
    }

    @Test
    fun `urgenza non valida restituisce il messaggio di validazione richiesto`() = runTest {
        val text = """
            [DA FARE]
            + CASA
            - PRIORITARIA
              Chiamare il medico
        """.trimIndent()

        val result = createUseCase().preview(text)

        assertTrue(result is ImportPreviewResult.Error)
        assertEquals(
            "Riga 3: Urgenza non valida: usa Urgente, A tempo perso o Eccezionale.",
            (result as ImportPreviewResult.Error).message,
        )
    }

    @Test
    fun `urgenza non valida viene rifiutata anche in un import misto`() = runTest {
        val text = "$textWithSpaghetti\n\n[DA FARE]\n+ CASA\n- PRIORITARIA\n  Chiamare il medico"

        val result = createUseCase().preview(text)

        assertTrue(result is ImportPreviewResult.Error)
        assertEquals(
            "Riga 8: Urgenza non valida: usa Urgente, A tempo perso o Eccezionale.",
            (result as ImportPreviewResult.Error).message,
        )
    }

    @Test
    fun `urgenza si reimposta quando cambia ambito`() = runTest {
        val text = """
            [DA FARE]
            + CASA
            - URGENTE
              Chiamare il medico
            + LAVORO
              Inviare il documento
        """.trimIndent()

        val result = createUseCase().preview(text)

        assertTrue(result is ImportPreviewResult.Error)
        assertEquals(
            "Riga 6: Urgenza non valida: usa Urgente, A tempo perso o Eccezionale.",
            (result as ImportPreviewResult.Error).message,
        )
    }

    @Test
    fun `riga non valida da fare in import misto segnala riga e non scrive`() = runTest {
        val catalog = FakeCatalogRepository()
        val shopping = FakeShoppingListRepository()
        val text = "$textWithSpaghetti\n\n[DA FARE]\n+ CASA\n- URGENTE\nazione senza indentazione"

        val result = createUseCase(catalog = catalog, shopping = shopping).preview(text)

        assertTrue(result is ImportPreviewResult.Error)
        assertEquals(
            "Riga 9: formato non valido nel blocco [DA FARE]. " +
                "Attesi + AMBITO, - URGENZA o un'azione indentata con due spazi.",
            (result as ImportPreviewResult.Error).message,
        )
        assertTrue(catalog.products.isEmpty())
        assertEquals(listOf(level3), catalog.level3s)
        assertTrue(shopping.items.isEmpty())
        assertTrue(shopping.actions.isEmpty())
    }

    @Test
    fun `blocco da fare senza azioni restituisce errore anche insieme ai prodotti`() = runTest {
        val emptyActionBlock = "[DA FARE]"
        val headersOnlyActionBlock = """
            [DA FARE]
            + CASA
            - URGENTE
        """.trimIndent()
        val mixedText = "$textWithSpaghetti\n\n$emptyActionBlock"

        for (text in listOf(emptyActionBlock, headersOnlyActionBlock, mixedText)) {
            val result = createUseCase().preview(text)

            assertTrue(result is ImportPreviewResult.Error)
            assertEquals(
                "Il blocco [DA FARE] è vuoto.",
                (result as ImportPreviewResult.Error).message,
            )
        }
    }

    @Test
    fun `preview salta duplicati spuntati ma conserva accenti ambito e urgenza distinti`() = runTest {
        val existing = ActionItem(
            text = "Chiamare il medico",
            scope = ActionScope.CASA,
            urgency = ActionUrgency.URGENTE,
            isChecked = true,
        )
        val shopping = FakeShoppingListRepository(initialActions = listOf(existing))
        val text = """
            [DA FARE]
            + CASA
            - URGENTE
              chiamare   IL medico
              CHIAMARE il MEDICO
              Chiamare il médicò
              Acquistare il pane
              ACQUISTARE   IL pane
            + SALUTE
            - URGENTE
              Chiamare il medico
            + CASA
            - ECCEZIONALE
              Chiamare il medico
        """.trimIndent()

        val useCase = createUseCase(shopping = shopping)
        val preview = useCase.preview(text) as ImportPreviewResult.Ready

        assertEquals(4, preview.plan.actionCount)
        assertEquals(3, preview.plan.skippedDuplicateActions)
        assertEquals("Chiamare il médicò", preview.plan.actions[0].text)
        assertEquals("Acquistare il pane", preview.plan.actions[1].text)
        assertEquals(ActionScope.SALUTE, preview.plan.actions[2].scope)
        assertEquals(ActionUrgency.ECCEZIONALE, preview.plan.actions[3].urgency)
        assertTrue(preview.plan.actions.none { it.text.equals("chiamare   IL medico", ignoreCase = true) })

        val result = useCase.execute(preview.plan) as ImportExecutionResult.Success

        assertEquals(4, result.importedActions)
        assertEquals(3, result.skippedDuplicateActions)
        assertEquals(5, shopping.actions.size)
        assertTrue(shopping.actions.first().isChecked)
        assertTrue(existing.isChecked)
    }

    @Test
    fun `preview solo azioni resta valido quando tutte sono gia presenti`() = runTest {
        val existing = ActionItem(
            text = "Pagare bolletta",
            scope = ActionScope.PRATICHE,
            urgency = ActionUrgency.URGENTE,
        )
        val shopping = FakeShoppingListRepository(initialActions = listOf(existing))
        val text = """
            [DA FARE]
            + PRATICHE
            - URGENTE
              Pagare bolletta
        """.trimIndent()

        val result = createUseCase(shopping = shopping).preview(text)

        assertTrue(result is ImportPreviewResult.Ready)
        assertEquals(0, (result as ImportPreviewResult.Ready).plan.actionCount)
        assertEquals(1, result.plan.skippedDuplicateActions)
    }

    @Test
    fun `execute ricontrolla i duplicati aggiunti dopo l anteprima`() = runTest {
        val shopping = FakeShoppingListRepository()
        val text = """
            [DA FARE]
            + CASA
            - URGENTE
              Portare fuori la spazzatura
        """.trimIndent()
        val useCase = createUseCase(shopping = shopping)
        val plan = (useCase.preview(text) as ImportPreviewResult.Ready).plan
        assertEquals(0, plan.skippedDuplicateActions)
        val existing = ActionItem(
            text = "Portare fuori la spazzatura",
            scope = ActionScope.CASA,
            urgency = ActionUrgency.URGENTE,
            isChecked = true,
        )
        shopping.actions += existing

        val result = useCase.execute(plan) as ImportExecutionResult.Success

        assertEquals(0, result.importedActions)
        assertEquals(1, result.skippedDuplicateActions)
        assertEquals(listOf(existing), shopping.actions)
        assertTrue(shopping.actions.single().isChecked)
    }

    @Test
    fun `categoria di primo livello sconosciuta viene rifiutata`() = runTest {
        val text = """
            [CATEGORIA INESISTENTE]
            + SOTTOCATEGORIA
            - PRODOTTI
              Qualcosa 1 pz
        """.trimIndent()

        val result = createUseCase().preview(text)

        assertTrue(result is ImportPreviewResult.Error)
        assertTrue((result as ImportPreviewResult.Error).message.contains("non è riconoscibile"))
    }

    @Test
    fun `vecchio percorso categoria risolve il prodotto nel nuovo reparto e conserva Bio`() = runTest {
        val strawberry = CanonicalProduct(
            id = 55,
            name = "Fragola",
            level3Id = 200,
            level3Name = "Frutti di bosco",
            level2Id = 20,
            level2Name = "Frutta fresca",
            level1Name = "Ortofrutta",
        )
        val catalog = FakeCatalogRepository(initialProducts = listOf(strawberry))
        val shopping = FakeShoppingListRepository()
        val useCase = createUseCase(catalog = catalog, shopping = shopping)
        val text = """
            [ORTOFRUTTA]
            + FRUTTA
            - FRUTTA SECCA
              Fragola Biologica 2 pz
        """.trimIndent()

        val preview = useCase.preview(text) as ImportPreviewResult.Ready
        val planned = preview.plan.items.single()
        assertEquals(strawberry.id, planned.productId)
        assertEquals("Ortofrutta", planned.level1Name)
        assertEquals("Frutta fresca", planned.level2Name)
        assertEquals("Bio", planned.variant)

        useCase.execute(preview.plan)
        assertEquals("Bio", shopping.items.single().variant)
    }

    @Test
    fun `sinonimo esatto legacy usa il prodotto e il percorso canonici`() = runTest {
        val canonical = CanonicalProduct(
            id = 77,
            name = "Bistecchiera",
            level3Id = 300,
            level3Name = "Padelle e bistecchiere",
            level2Id = 30,
            level2Name = "Cottura",
            level1Name = "Cucina e tavola",
        )
        val catalog = FakeCatalogRepository(
            initialProducts = listOf(canonical),
            exactSynonyms = mapOf("padella griglia" to canonical),
        )
        val text = """
            [PASTA, RISO E CEREALI]
            + PASTA SECCA
            - SPAGHETTI
              padella griglia 1 pz
        """.trimIndent()

        val preview = createUseCase(catalog = catalog).preview(text) as ImportPreviewResult.Ready
        val planned = preview.plan.items.single()

        assertEquals(canonical.id, planned.productId)
        assertEquals("Cucina e tavola", planned.level1Name)
        assertEquals("Cottura", planned.level2Name)
        assertEquals("Padelle e bistecchiere", planned.level3Name)
        assertEquals(canonical.level3Id, planned.level3Id)
    }

    @Test
    fun `sottocategoria sconosciuta viene rifiutata`() = runTest {
        val text = """
            [PASTA, RISO E CEREALI]
            + SOTTOCATEGORIA INESISTENTE
            - PRODOTTI
              Qualcosa 1 pz
        """.trimIndent()

        val result = createUseCase().preview(text)

        assertTrue(result is ImportPreviewResult.Error)
        assertTrue((result as ImportPreviewResult.Error).message.contains("SOTTOCATEGORIA INESISTENTE"))
    }

    @Test
    fun `execute crea categoria e prodotto mancanti e inserisce la voce`() = runTest {
        val catalog = FakeCatalogRepository()
        val shopping = FakeShoppingListRepository()
        val text = """
            [PASTA, RISO E CEREALI]
            + PASTA SECCA
            - PENNE
              Penne Barilla 2 pz
        """.trimIndent()

        val useCase = createUseCase(catalog = catalog, shopping = shopping)
        val preview = useCase.preview(text) as ImportPreviewResult.Ready
        val result = useCase.execute(preview.plan)

        assertTrue(result is ImportExecutionResult.Success)
        val success = result as ImportExecutionResult.Success
        assertEquals(1, success.createdCategories)
        assertEquals(1, success.createdProducts)
        assertEquals(1, catalog.products.size)
        assertEquals("Penne", catalog.products.single().name)
        assertEquals("Penne", catalog.level3s.first { it.id == catalog.products.single().level3Id }.name)
        assertEquals(1, shopping.items.size)
        assertEquals(2.0, shopping.items.single().quantity, 0.0)
        assertEquals(StandardUnit.PIECE, shopping.items.single().unit)
        assertEquals("Barilla", shopping.items.single().brand)
    }

    @Test
    fun `execute sostituisce la quantita della voce gia in lista`() = runTest {
        val catalog = FakeCatalogRepository(initialProducts = listOf(spaghetti))
        val existing = ShoppingItem(
            id = "existing",
            productId = spaghetti.id,
            quantity = 1.0,
            unit = StandardUnit.PIECE,
        )
        val shopping = FakeShoppingListRepository(mutableListOf(existing))

        val useCase = createUseCase(catalog = catalog, shopping = shopping)
        val preview = useCase.preview(textWithSpaghetti) as ImportPreviewResult.Ready
        val result = useCase.execute(preview.plan)

        assertTrue(result is ImportExecutionResult.Success)
        val success = result as ImportExecutionResult.Success
        assertEquals(1, shopping.items.size)
        assertEquals(2.0, shopping.items.single().quantity, 0.0)
        assertEquals(1, success.updatedExisting)
    }

    @Test
    fun `righe ripetute importate nella lista vuota restano distinte`() = runTest {
        val catalog = FakeCatalogRepository(initialProducts = listOf(spaghetti))
        val shopping = FakeShoppingListRepository()
        val useCase = createUseCase(catalog = catalog, shopping = shopping)
        val input = """
            [PASTA, RISO E CEREALI]
            + PASTA SECCA
            - SPAGHETTI
              Spaghetti 1 kg
              Spaghetti 2 kg
        """.trimIndent()
        val plan = (useCase.preview(input) as ImportPreviewResult.Ready).plan
        assertTrue(useCase.execute(plan) is ImportExecutionResult.Success)
        assertEquals(listOf(1.0, 2.0), shopping.items.map { it.quantity })
    }

    @Test
    fun `execute conserva la marca e la variante della riga esportata`() = runTest {
        val catalog = FakeCatalogRepository(initialProducts = listOf(spaghetti))
        val shopping = FakeShoppingListRepository()

        val useCase = createUseCase(catalog = catalog, shopping = shopping)
        val preview = useCase.preview(textWithSpaghetti) as ImportPreviewResult.Ready
        useCase.execute(preview.plan)

        val item = shopping.items.single()
        assertEquals("Barilla", item.brand)
        assertEquals("Integrale", item.variant)
    }

    @Test
    fun `prodotto nuovo riconosce variante prima della marca`() = runTest {
        val catalog = FakeCatalogRepository()
        val shopping = FakeShoppingListRepository()
        val text = """
            [PASTA, RISO E CEREALI]
            + PASTA SECCA
            - PENNE
              Penne integrale Barilla 2 pz
        """.trimIndent()

        val useCase = createUseCase(catalog = catalog, shopping = shopping)
        val preview = useCase.preview(text) as ImportPreviewResult.Ready
        val planned = preview.plan.items.single()

        assertEquals("Penne", planned.productName)
        assertEquals("Barilla", planned.brand)
        assertEquals("Integrale", planned.variant)

        useCase.execute(preview.plan)
        assertEquals("Penne", catalog.products.single().name)
        assertEquals("Barilla", shopping.items.single().brand)
        assertEquals("Integrale", shopping.items.single().variant)
    }

    @Test
    fun `prodotto nuovo senza marca mantiene il nome intero`() = runTest {
        val catalog = FakeCatalogRepository()
        val shopping = FakeShoppingListRepository()
        val text = """
            [PASTA, RISO E CEREALI]
            + PASTA SECCA
            - PENNE
              Penne rigate 2 pz
        """.trimIndent()

        val useCase = createUseCase(catalog = catalog, shopping = shopping)
        val preview = useCase.preview(text) as ImportPreviewResult.Ready
        useCase.execute(preview.plan)

        assertNotNull(catalog.products.singleOrNull())
        assertEquals("Penne rigate", catalog.products.single().name)
    }

    private inner class FakeCatalogRepository(
        initialProducts: List<CanonicalProduct> = emptyList(),
        private val exactSynonyms: Map<String, CanonicalProduct> = emptyMap(),
    ) : CatalogRepository {

        val level3s = mutableListOf(level3)
        val products = initialProducts.toMutableList()
        private var nextProductId = 1_000L
        private var nextLevel3Id = 1_000L

        override fun search(query: String): Flow<List<CanonicalProduct>> =
            flowOf(products.filter { it.name.contains(query, ignoreCase = true) })

        override suspend fun getById(id: Long): CanonicalProduct? =
            products.firstOrNull { it.id == id }

        override suspend fun getByExactSynonym(term: String): CanonicalProduct? =
            exactSynonyms.entries.firstOrNull { it.key.equals(term, ignoreCase = true) }?.value

        override fun getTaxonomy(): Flow<List<TaxonomyLevel>> =
            flowOf(listOf(level1, level2) + level3s)

        override suspend fun getByLevel3(level3Id: Long): List<CanonicalProduct> =
            products.filter { it.level3Id == level3Id }

        override suspend fun insertProduct(name: String, level3Id: Long): CanonicalProduct {
            val product = CanonicalProduct(
                id = nextProductId++,
                name = name,
                level3Id = level3Id,
                isUserDefined = true,
            )
            products += product
            return product
        }

        override suspend fun getLevel3ByLevel2(level2Id: Long): List<TaxonomyLevel.Level3> =
            level3s.filter { it.level2Id == level2Id }

        override suspend fun insertLevel3(name: String, level2Id: Long): TaxonomyLevel.Level3 {
            val level3 = TaxonomyLevel.Level3(
                id = nextLevel3Id++,
                name = name,
                sortOrder = level3s.size + 1,
                level2Id = level2Id,
                isUserDefined = true,
            )
            level3s += level3
            return level3
        }
    }

    private class FakeShoppingListRepository(
        initialItems: MutableList<ShoppingItem> = mutableListOf(),
        initialActions: List<ActionItem> = emptyList(),
    ) : ShoppingListRepository {

        val items = initialItems
        val actions = initialActions.toMutableList()

        override fun getAllItems(): Flow<List<ShoppingItem>> = flowOf(items.toList())

        override fun getActiveItems(): Flow<List<ShoppingItem>> =
            flowOf(items.filter { !it.isChecked })

        override fun getCheckedItems(): Flow<List<ShoppingItem>> =
            flowOf(items.filter { it.isChecked })

        override suspend fun insert(item: ShoppingItem) {
            items += item
        }

        override suspend fun update(item: ShoppingItem) {
            val index = items.indexOfFirst { it.id == item.id }
            if (index >= 0) items[index] = item
        }

        override suspend fun delete(itemId: String) {
            items.removeAll { it.id == itemId }
        }

        override suspend fun getByProductId(productId: Long): ShoppingItem? =
            items.firstOrNull { it.productId == productId && !it.isChecked }

        override suspend fun checkout(checkedItemIds: List<String>): Boolean {
            items.removeAll { it.id in checkedItemIds }
            return true
        }

        override suspend fun addAction(action: ActionItem) {
            actions += action
        }

        override suspend fun checkDuplicateAction(
            normalizedText: String,
            scope: ActionScope,
            urgency: ActionUrgency,
            excludeActionId: String?,
        ): Boolean = actions.any { existing ->
            existing.id != excludeActionId &&
                existing.normalizedText == normalizedText &&
                existing.scope == scope &&
                existing.urgency == urgency
        }

        override fun getAttributeSuggestions(): Flow<AttributeSuggestions> =
            flowOf(
                AttributeSuggestions(
                    brands = ProductAttribute.defaultBrands,
                    variants = listOf("Integrale"),
                )
            )
    }

    private class FakeUserAttributeRepository : UserAttributeRepository {
        override fun observe(type: UserAttributeType): Flow<List<UserAttribute>> =
            flowOf(emptyList())

        override suspend fun remember(type: UserAttributeType, rawValue: String) = Unit

        override suspend fun rename(
            id: Long,
            type: UserAttributeType,
            rawValue: String,
        ): RenameUserAttributeResult = RenameUserAttributeResult.Invalid

        override suspend fun delete(id: Long): Boolean = false
    }
}
