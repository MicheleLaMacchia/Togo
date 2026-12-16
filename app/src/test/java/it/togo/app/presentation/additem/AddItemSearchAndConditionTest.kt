package it.togo.app.presentation.additem

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import it.togo.app.domain.model.CanonicalProduct
import it.togo.app.domain.model.CatalogCategoryResult
import it.togo.app.ui.theme.TogoTheme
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
class AddItemSearchAndConditionTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Before
    fun setup() {
        stopKoin()
    }

    @Test
    fun `ricerca generale tronca a 8 con footer informativo`() {
        val products = (1L..10L).map { idx ->
            CanonicalProduct(id = idx, name = "Prodotto $idx", level3Id = 5L, level3Name = "Pasta")
        }

        composeRule.setContent {
            TogoTheme(darkTheme = false) {
                ProductSearchField(
                    query = "prodotto",
                    onQueryChange = {},
                    results = products,
                    categoryResults = emptyList(),
                    activeCategory = null,
                    isSearching = false,
                    onProductClick = {},
                    onCategoryClick = {},
                    onClearCategoryFilter = {},
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNode(hasScrollAction())
            .performScrollToNode(hasText("Mostrati 8 di 10 risultati. Continua a scrivere per affinare."))
        composeRule.onNodeWithText("Mostrati 8 di 10 risultati. Continua a scrivere per affinare.")
            .assertIsDisplayed()
        composeRule.onNodeWithText("Prodotto 10").assertDoesNotExist()
    }

    @Test
    fun `filtro categoria mostra tutti i prodotti senza limite a 8`() {
        val products = (1L..10L).map { idx ->
            CanonicalProduct(id = idx, name = "Prodotto $idx", level3Id = 5L, level3Name = "Pasta")
        }
        val category = CatalogCategoryResult(
            id = 5L,
            name = "Pasta",
            level1Name = "Alimentari",
            level2Name = "Dispensa",
            productCount = 10,
        )

        composeRule.setContent {
            TogoTheme(darkTheme = false) {
                ProductSearchField(
                    query = "",
                    onQueryChange = {},
                    results = products,
                    categoryResults = emptyList(),
                    activeCategory = category,
                    isSearching = false,
                    onProductClick = {},
                    onCategoryClick = {},
                    onClearCategoryFilter = {},
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText("Prodotto 10"))
        composeRule.onNodeWithText("Prodotto 10").assertIsDisplayed()
        composeRule.onNodeWithText("Mostrati 8 di 10 risultati", substring = true).assertDoesNotExist()
    }

    @Test
    fun `conditionDropdown offre opzione Nessuna per azzerare conservazione selezionata`() {
        val product = CanonicalProduct(id = 1L, name = "Mozzarella", level3Id = 10L, level3Name = "Formaggi freschi")
        var currentCondition = "fresco"

        composeRule.setContent {
            TogoTheme(darkTheme = false) {
                AttributeSection(
                    product = product,
                    brand = "",
                    onBrandChange = {},
                    brandSuggestions = emptyList(),
                    variant = "",
                    onVariantChange = {},
                    variantSuggestions = emptyList(),
                    condition = currentCondition,
                    onConditionChange = { currentCondition = it },
                )
            }
        }

        composeRule.onNodeWithText("fresco").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Nessuna").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        assertEquals("", currentCondition)
    }
}
