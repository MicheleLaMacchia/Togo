package it.togo.app.domain.usecase

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import it.togo.app.domain.importlist.ImportParseResult
import it.togo.app.domain.importlist.ShoppingListImportParser
import it.togo.app.domain.model.ActionItem
import it.togo.app.domain.model.ActionScope
import it.togo.app.domain.model.ActionUrgency
import it.togo.app.domain.model.CanonicalProduct
import it.togo.app.domain.model.RenameUserAttributeResult
import it.togo.app.domain.model.ShoppingItem
import it.togo.app.domain.model.StandardUnit
import it.togo.app.domain.model.TaxonomyLevel
import it.togo.app.domain.model.UserAttribute
import it.togo.app.domain.model.UserAttributeType
import it.togo.app.domain.repository.CatalogRepository
import it.togo.app.domain.repository.ShoppingListRepository
import it.togo.app.domain.repository.UserAttributeRepository
import it.togo.app.presentation.settings.ImportListScreen
import it.togo.app.presentation.settings.ImportListViewModel
import it.togo.app.presentation.settings.ImportPreviewDialog
import it.togo.app.presentation.settings.buildImportSuccessMessage
import it.togo.app.ui.theme.TogoTheme
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Phase3ExportImportRoundTripTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private class FakeCatalogRepo(
        private val taxonomy: List<TaxonomyLevel>,
        private val products: MutableList<CanonicalProduct>,
    ) : CatalogRepository {
        private var nextProductId = 100L
        private var nextLevel3Id = 500L

        override fun search(query: String): Flow<List<CanonicalProduct>> = flowOf(
            products.filter { it.name.contains(query, ignoreCase = true) }
        )

        override suspend fun getById(id: Long): CanonicalProduct? =
            products.firstOrNull { it.id == id }

        override fun getTaxonomy(): Flow<List<TaxonomyLevel>> = flowOf(taxonomy)

        override suspend fun getByLevel3(level3Id: Long): List<CanonicalProduct> =
            products.filter { it.level3Id == level3Id }

        override suspend fun getLevel3ByLevel2(level2Id: Long): List<TaxonomyLevel.Level3> =
            taxonomy.filterIsInstance<TaxonomyLevel.Level3>().filter { it.level2Id == level2Id }

        override suspend fun insertProduct(name: String, level3Id: Long): CanonicalProduct {
            val p = CanonicalProduct(
                id = ++nextProductId,
                name = name,
                level3Id = level3Id,
                isUserDefined = true,
            )
            products += p
            return p
        }

        override suspend fun insertLevel3(name: String, level2Id: Long): TaxonomyLevel.Level3 =
            TaxonomyLevel.Level3(
                id = ++nextLevel3Id,
                name = name,
                sortOrder = 99,
                level2Id = level2Id,
                isUserDefined = true,
            )
    }

    private class FakeShoppingRepo(
        initialItems: List<ShoppingItem> = emptyList(),
    ) : ShoppingListRepository {
        private val itemsFlow = MutableStateFlow(initialItems)
        private val actionsFlow = MutableStateFlow<List<ActionItem>>(emptyList())

        override fun getAllItems(): Flow<List<ShoppingItem>> = itemsFlow
        override fun getActiveItems(): Flow<List<ShoppingItem>> =
            itemsFlow.map { list -> list.filter { !it.isChecked } }

        override fun getCheckedItems(): Flow<List<ShoppingItem>> =
            itemsFlow.map { list -> list.filter { it.isChecked } }

        override suspend fun insert(item: ShoppingItem) {
            itemsFlow.value = itemsFlow.value + item
        }

        override suspend fun update(item: ShoppingItem) {
            itemsFlow.value = itemsFlow.value.map { if (it.id == item.id) item else it }
        }

        override suspend fun delete(itemId: String) {
            itemsFlow.value = itemsFlow.value.filterNot { it.id == itemId }
        }

        override suspend fun getByProductId(productId: Long): ShoppingItem? =
            itemsFlow.value.firstOrNull { it.productId == productId && !it.isChecked }

        override suspend fun checkout(checkedItemIds: List<String>): Boolean = true

        override fun getActions(): Flow<List<ActionItem>> = actionsFlow

        override suspend fun addAction(action: ActionItem) {
            actionsFlow.value = actionsFlow.value + action
        }

        override suspend fun checkDuplicateAction(
            normalizedText: String,
            scope: ActionScope,
            urgency: ActionUrgency,
            excludeActionId: String?,
        ): Boolean = actionsFlow.value.any {
            !it.isChecked &&
                it.id != excludeActionId &&
                it.normalizedText == normalizedText &&
                it.scope == scope &&
                it.urgency == urgency
        }
    }

    private class FakeAttrRepo(
        private val brands: List<String> = emptyList(),
        private val variants: List<String> = emptyList(),
    ) : UserAttributeRepository {
        override fun observe(type: UserAttributeType): Flow<List<UserAttribute>> {
            val list = if (type == UserAttributeType.BRAND) brands else variants
            return flowOf(list.mapIndexed { idx, v -> UserAttribute(idx.toLong() + 1L, type, v) })
        }

        override suspend fun remember(type: UserAttributeType, rawValue: String) = Unit
        override suspend fun rename(id: Long, type: UserAttributeType, rawValue: String) =
            RenameUserAttributeResult.Invalid

        override suspend fun delete(id: Long): Boolean = false
    }

    private val taxonomy = listOf(
        TaxonomyLevel.Level1(1L, "Latticini", 1),
        TaxonomyLevel.Level2(2L, "Formaggi", 1, 1L),
        TaxonomyLevel.Level3(3L, "Mozzarella", 1, 2L),
        TaxonomyLevel.Level1(4L, "Dispensa", 2),
        TaxonomyLevel.Level2(5L, "Pasta", 1, 4L),
        TaxonomyLevel.Level3(6L, "Pasta di semola", 1, 5L),
        TaxonomyLevel.Level1(7L, "Surgelati", 3),
        TaxonomyLevel.Level2(8L, "Pizze", 1, 7L),
        TaxonomyLevel.Level3(9L, "Pizza surgelata", 1, 8L),
        TaxonomyLevel.Level1(10L, "Altri acquisti", 99),
        TaxonomyLevel.Level2(100L, "Da classificare", 1, 10L),
        TaxonomyLevel.Level3(454L, "Alimentari da classificare", 1, 100L),
    )

    @Test
    fun `shareList routes uncategorized item to Alimentari da classificare and includes condition`() = runBlocking {
        val mozzarella = CanonicalProduct(id = 1L, name = "Mozzarella", level3Id = 3L)
        val orphanItem = ShoppingItem(
            id = "orphan-1",
            productId = 999L,
            quantity = 1.0,
            unit = StandardUnit.PIECE,
            productName = "Biscotti della nonna",
            level3Id = null,
        )
        val mozzarellaItem = ShoppingItem(
            id = "moz-1",
            productId = 1L,
            quantity = 2.0,
            unit = StandardUnit.PIECE,
            brand = "Santa Lucia",
            variant = "Affumicata",
            condition = "Fresco",
        )
        val shareUseCase = ShareListUseCase(
            shoppingListRepository = FakeShoppingRepo(listOf(mozzarellaItem, orphanItem)),
            catalogRepository = FakeCatalogRepo(taxonomy, mutableListOf(mozzarella)),
        )

        val shared = shareUseCase(ShareListUseCase.Part.SHOPPING)!!
            .getStringExtra(android.content.Intent.EXTRA_TEXT)!!

        assertTrue(shared.contains("Mozzarella Santa Lucia Affumicata Fresco 2 pz"))
        assertTrue(shared.contains("- ALIMENTARI DA CLASSIFICARE"))
        assertTrue(shared.contains("  Biscotti della nonna 1 pz"))
    }

    @Test
    fun `roundTrip preserves condition without stealing condition words inside product name`() = runBlocking {
        val mozzarella = CanonicalProduct(id = 1L, name = "Mozzarella", level3Id = 3L)
        val pizzaSurgelata = CanonicalProduct(id = 2L, name = "Pizza Surgelata", level3Id = 9L)
        val shareRepo = FakeShoppingRepo(
            listOf(
                ShoppingItem(
                    productId = 1L,
                    quantity = 2.0,
                    unit = StandardUnit.PIECE,
                    brand = "Santa Lucia",
                    variant = "Affumicata",
                    condition = "Fresco",
                ),
                ShoppingItem(
                    productId = 2L,
                    quantity = 1.0,
                    unit = StandardUnit.PIECE,
                    brand = "Buitoni",
                ),
            )
        )
        val catalog = FakeCatalogRepo(taxonomy, mutableListOf(mozzarella, pizzaSurgelata))
        val exported = ShareListUseCase(shareRepo, catalog)(ShareListUseCase.Part.SHOPPING)!!
            .getStringExtra(android.content.Intent.EXTRA_TEXT)!!

        val targetRepo = FakeShoppingRepo()
        val importUseCase = ImportShoppingListUseCase(
            catalogRepository = catalog,
            shoppingListRepository = targetRepo,
            userAttributeRepository = FakeAttrRepo(brands = listOf("Santa Lucia", "Buitoni")),
        )
        val preview = importUseCase.preview(exported) as ImportPreviewResult.Ready
        val result = importUseCase.execute(preview.plan)
        assertTrue(result is ImportExecutionResult.Success)

        val imported = targetRepo.getActiveItems().first()
        val moz = imported.first { it.productId == 1L }
        assertEquals("Santa Lucia", moz.brand)
        assertEquals("Affumicata", moz.variant)
        assertEquals("Fresco", moz.condition)

        val pizza = imported.first { it.productId == 2L }
        assertEquals("Buitoni", pizza.brand)
        assertNull(pizza.condition)
    }

    @Test
    fun `execute matches by composite identity so different brands of same product do not overwrite`() = runBlocking {
        val spaghetti = CanonicalProduct(id = 10L, name = "Spaghetti", level3Id = 6L)
        val existingBarilla = ShoppingItem(
            id = "sp-barilla",
            productId = 10L,
            quantity = 1.0,
            unit = StandardUnit.PACKAGE,
            brand = "Barilla",
            variant = "N.5",
        )
        val shoppingRepo = FakeShoppingRepo(listOf(existingBarilla))
        val catalog = FakeCatalogRepo(taxonomy, mutableListOf(spaghetti))
        val importUseCase = ImportShoppingListUseCase(
            catalogRepository = catalog,
            shoppingListRepository = shoppingRepo,
            userAttributeRepository = FakeAttrRepo(brands = listOf("Barilla", "De Cecco")),
        )

        val input = """
            [DISPENSA]
            + PASTA
            - PASTA DI SEMOLA
              Spaghetti De Cecco 2 conf
        """.trimIndent()

        val preview = importUseCase.preview(input) as ImportPreviewResult.Ready
        val exec = importUseCase.execute(preview.plan) as ImportExecutionResult.Success

        assertEquals(0, exec.updatedExisting)
        val active = shoppingRepo.getActiveItems().first()
        assertEquals(2, active.size)
        assertTrue(active.any { it.brand == "Barilla" && it.quantity == 1.0 })
        assertTrue(active.any { it.brand == "De Cecco" && it.quantity == 2.0 })
    }

    @Test
    fun `multiple DA FARE blocks reset scope across blocks and validate empty trailing block`() = runBlocking {
        val text = """
            [DA FARE]
            + CASA
            - URGENTE
              Chiamare idraulico

            [DA FARE]
            - A TEMPO PERSO
              Comprare quaderni
        """.trimIndent()

        val parseOk = ShoppingListImportParser.parse(text)
        assertTrue(parseOk is ImportParseResult.Success)
        val importUseCase = ImportShoppingListUseCase(
            FakeCatalogRepo(taxonomy, mutableListOf()),
            FakeShoppingRepo(),
            FakeAttrRepo(),
        )
        val preview = importUseCase.preview(text) as ImportPreviewResult.Ready
        assertEquals(2, preview.plan.actions.size)
        assertEquals(ActionScope.CASA, preview.plan.actions[0].scope)
        assertEquals(ActionScope.ALTRO, preview.plan.actions[1].scope)

        val invalidTrailingEmpty = """
            [DA FARE]
            + CASA
            - URGENTE
              Chiamare idraulico

            [DA FARE]
        """.trimIndent()
        val parseErr = ShoppingListImportParser.parse(invalidTrailingEmpty)
        assertTrue(parseErr is ImportParseResult.Error)
    }

    @Test
    fun `buildImportSuccessMessage omits zero counts and returns non-empty fallback when all zero`() {
        val sparse = ImportExecutionResult.Success(
            imported = 2,
            importedActions = 1,
            updatedExisting = 0,
            createdProducts = 0,
            createdCategories = 0,
            skippedDuplicateActions = 0,
        )
        val msg = buildImportSuccessMessage(sparse)
        assertEquals(
            "Importazione completata. Prodotti importati: 2. Azione importata: 1.",
            msg,
        )
        assertFalse(msg.contains("0"))

        val zero = ImportExecutionResult.Success(0, 0, 0, 0, 0, 0)
        assertEquals("Importazione completata. Nessun nuovo elemento.", buildImportSuccessMessage(zero))
    }

    @Test
    fun `ImportListScreen includes DA FARE example shows inline assertive error and disables empty confirm`() {
        val vm = ImportListViewModel(
            catalogRepository = FakeCatalogRepo(taxonomy, mutableListOf()),
            shoppingListRepository = FakeShoppingRepo(),
            userAttributeRepository = FakeAttrRepo(),
        )

        composeTestRule.setContent {
            TogoTheme(darkTheme = false) {
                ColumnWrapper {
                    ImportListScreen(viewModel = vm, onBack = {})
                }
            }
        }

        composeTestRule.onNode(SemanticsMatcher("has_da_fare") { node ->
            val texts = node.config.getOrNull(SemanticsProperties.Text) ?: emptyList()
            texts.any { it.text.contains("[DA FARE]") && it.text.contains("Comprare batterie") }
        }).assertExists()

        composeTestRule.runOnIdle {
            vm.onTextChange("testo invalido")
            vm.analyze()
        }
        composeTestRule.waitUntil(5_000) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            vm.uiState.value.errorMessage != null
        }
        composeTestRule.onNodeWithText("Impossibile importare").assertExists()
        composeTestRule.onNodeWithText("OK").assertDoesNotExist()
    }

    @Test
    fun `ImportPreviewDialog disables confirm when plan has zero products and zero actions`() {
        composeTestRule.setContent {
            TogoTheme(darkTheme = false) {
                ImportPreviewDialog(
                    plan = ImportPlan(items = emptyList(), actions = emptyList()),
                    isImporting = false,
                    onConfirm = {},
                    onDismiss = {},
                )
            }
        }

        composeTestRule.onNodeWithText("Importa 0 prodotti e 0 azioni").assertIsNotEnabled()
    }

    @androidx.compose.runtime.Composable
    private fun ColumnWrapper(content: @androidx.compose.runtime.Composable () -> Unit) = content()
}

private fun <T> androidx.compose.ui.semantics.SemanticsConfiguration.getOrNull(
    key: androidx.compose.ui.semantics.SemanticsPropertyKey<T>,
): T? = if (contains(key)) this[key] else null
