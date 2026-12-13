package it.togo.app.presentation.settings

import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import it.togo.app.domain.model.CanonicalProduct
import it.togo.app.domain.model.RenameUserAttributeResult
import it.togo.app.domain.model.TaxonomyLevel
import it.togo.app.domain.model.UserAttribute
import it.togo.app.domain.model.UserAttributeType
import it.togo.app.domain.repository.CatalogRepository
import it.togo.app.domain.repository.UserAttributeRepository
import it.togo.app.ui.theme.TogoTheme
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class EditDialogsRegressionTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    @Before
    fun setup() {
        stopKoin()
    }

    @Test
    fun `EditAttributeDialog shows duplicate error inline inside dialog instead of hidden behind dialog`() {
        val brands = MutableStateFlow(
            listOf(
                UserAttribute(id = 1L, type = UserAttributeType.BRAND, value = "Miamarca"),
                UserAttribute(id = 2L, type = UserAttributeType.BRAND, value = "Altramarca"),
            )
        )
        val attrRepo = object : UserAttributeRepository {
            override fun observe(type: UserAttributeType): Flow<List<UserAttribute>> =
                if (type == UserAttributeType.BRAND) brands else flowOf(emptyList())

            override suspend fun remember(type: UserAttributeType, rawValue: String) = Unit

            override suspend fun rename(
                id: Long,
                type: UserAttributeType,
                rawValue: String,
            ): RenameUserAttributeResult {
                val existing = brands.value.firstOrNull {
                    it.id != id && it.value.equals(rawValue.trim(), ignoreCase = true)
                }
                if (existing != null) return RenameUserAttributeResult.Duplicate(existing)
                brands.value = brands.value.map {
                    if (it.id == id) it.copy(value = rawValue.trim()) else it
                }
                return RenameUserAttributeResult.Renamed(brands.value.first { it.id == id })
            }

            override suspend fun delete(id: Long): Boolean = true
        }
        val catalogRepo = object : CatalogRepository {
            override fun search(query: String) = flowOf(emptyList<CanonicalProduct>())
            override suspend fun getById(id: Long): CanonicalProduct? = null
            override fun getTaxonomy() = flowOf(emptyList<TaxonomyLevel>())
        }
        val vm = UserDataViewModel(catalogRepo, attrRepo)

        composeTestRule.setContent {
            TogoTheme(darkTheme = false) {
                UserAttributesScreen(
                    viewModel = vm,
                    type = UserAttributeType.BRAND,
                    onBack = {},
                )
            }
        }

        composeTestRule.onNodeWithContentDescription("Modifica Miamarca").performClick()
        composeTestRule.onNodeWithText("Modifica valore").assertIsDisplayed()

        // Tenta rinomina su nome duplicato: l'errore deve comparire dentro al dialog!
        composeTestRule.onNode(hasSetTextAction()).performTextClearance()
        composeTestRule.onNode(hasSetTextAction()).performTextInput("Altramarca")
        composeTestRule.onNodeWithText("Salva").performClick()
        composeTestRule.onNodeWithText("«Altramarca» esiste già").assertIsDisplayed()

        // Rinomina valida: il dialog si chiude e la lista aggiorna il valore.
        composeTestRule.onNode(hasSetTextAction()).performTextClearance()
        composeTestRule.onNode(hasSetTextAction()).performTextInput("Nuovamarca")
        composeTestRule.onNodeWithText("Salva").performClick()
        composeTestRule.waitUntil(3_000) {
            composeTestRule.onAllNodesWithText("Modifica valore").fetchSemanticsNodes().isEmpty()
        }
        assertEquals("Nuovamarca", brands.value.first { it.id == 1L }.value)
    }

    @Test
    fun `EditProductDialog shows duplicate error inline inside dialog`() {
        val products = MutableStateFlow(
            listOf(
                CanonicalProduct(
                    id = 101L,
                    name = "Quinoa bianca",
                    level3Id = 3L,
                    level1Id = 1L,
                    level1Name = "Dispensa",
                    level2Id = 2L,
                    level2Name = "Cereali",
                    level3Name = "Quinoa",
                    isUserDefined = true,
                ),
                CanonicalProduct(
                    id = 102L,
                    name = "Quinoa rossa",
                    level3Id = 3L,
                    level1Id = 1L,
                    level1Name = "Dispensa",
                    level2Id = 2L,
                    level2Name = "Cereali",
                    level3Name = "Quinoa",
                    isUserDefined = true,
                ),
            )
        )
        val taxonomy = listOf(
            TaxonomyLevel.Level1(id = 1L, name = "Dispensa", sortOrder = 1),
            TaxonomyLevel.Level2(id = 2L, name = "Cereali", sortOrder = 1, level1Id = 1L),
            TaxonomyLevel.Level3(id = 3L, name = "Quinoa", sortOrder = 1, level2Id = 2L),
        )
        val catalogRepo = object : CatalogRepository {
            override fun search(query: String) = flowOf(emptyList<CanonicalProduct>())
            override suspend fun getById(id: Long) = products.value.firstOrNull { it.id == id }
            override fun getTaxonomy() = flowOf(taxonomy)
            override fun getUserProducts() = products
            override suspend fun getByLevel3(level3Id: Long) = products.value.filter { it.level3Id == level3Id }
            override suspend fun updateUserProduct(id: Long, name: String, level3Id: Long): Boolean {
                products.value = products.value.map {
                    if (it.id == id) it.copy(name = name, level3Id = level3Id) else it
                }
                return true
            }
        }
        val attrRepo = object : UserAttributeRepository {
            override fun observe(type: UserAttributeType) = flowOf(emptyList<UserAttribute>())
            override suspend fun remember(type: UserAttributeType, rawValue: String) = Unit
            override suspend fun rename(id: Long, type: UserAttributeType, rawValue: String) =
                RenameUserAttributeResult.Invalid
            override suspend fun delete(id: Long) = false
        }
        val vm = UserDataViewModel(catalogRepo, attrRepo)

        composeTestRule.setContent {
            TogoTheme(darkTheme = false) {
                UserProductsScreen(viewModel = vm, onBack = {})
            }
        }

        composeTestRule.onNodeWithContentDescription("Modifica Quinoa bianca").performClick()
        composeTestRule.onNodeWithText("Modifica prodotto").assertIsDisplayed()

        // Primo OutlinedTextField è Nome
        composeTestRule.onAllNodes(hasSetTextAction())[0].performTextClearance()
        composeTestRule.onAllNodes(hasSetTextAction())[0].performTextInput("Quinoa rossa")
        composeTestRule.onNodeWithText("Salva").performClick()
        composeTestRule.onNodeWithText("Esiste già un prodotto con questo nome nella categoria scelta")
            .assertIsDisplayed()

        composeTestRule.onAllNodes(hasSetTextAction())[0].performTextClearance()
        composeTestRule.onAllNodes(hasSetTextAction())[0].performTextInput("Quinoa tricolore")
        composeTestRule.onNodeWithText("Salva").performClick()
        composeTestRule.waitUntil(3_000) {
            composeTestRule.onAllNodesWithText("Modifica prodotto").fetchSemanticsNodes().isEmpty()
        }
        assertEquals("Quinoa tricolore", products.value.first { it.id == 101L }.name)
    }
}
