package it.togo.app.presentation.rules

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.semantics.SemanticsProperties
import it.togo.app.domain.model.CanonicalProduct
import it.togo.app.domain.model.CatalogCategoryResult
import it.togo.app.domain.model.LearnedRule
import it.togo.app.domain.model.TaxonomyLevel
import it.togo.app.domain.repository.CatalogRepository
import it.togo.app.domain.repository.LearnedRulesRepository
import it.togo.app.domain.usecase.LearnedRuleManager
import it.togo.app.ui.theme.TogoTheme
import kotlinx.coroutines.Dispatchers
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
class LearnedRulesScreenTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Before
    fun setup() {
        stopKoin()
    }

    private fun createViewModel(): Pair<LearnedRulesViewModel, FakeRulesRepo> {
        val rule1 = LearnedRule(
            id = "r1",
            userExpression = "caffè espresso",
            productId = 1L,
            level3Id = 10L,
        )
        val rule2 = LearnedRule(
            id = "r2",
            userExpression = "miele bio",
            productId = 2L,
            level3Id = 20L,
        )
        val rulesRepo = FakeRulesRepo(listOf(rule1, rule2))
        val catalogRepo = FakeCatalogRepo(
            products = listOf(
                CanonicalProduct(id = 1L, name = "Caffè", level3Id = 10L),
                CanonicalProduct(id = 2L, name = "Miele", level3Id = 20L),
            ),
            taxonomy = listOf(
                TaxonomyLevel.Level1(id = 1L, name = "Dispensa", sortOrder = 1),
                TaxonomyLevel.Level2(id = 2L, name = "Colazione", sortOrder = 1, level1Id = 1L),
                TaxonomyLevel.Level3(id = 10L, name = "Caffè e tè", sortOrder = 1, level2Id = 2L, isUserDefined = false),
                TaxonomyLevel.Level3(id = 20L, name = "Dolcificanti custom", sortOrder = 2, level2Id = 2L, isUserDefined = true),
            ),
        )
        val vm = LearnedRulesViewModel(
            learnedRuleManager = LearnedRuleManager(rulesRepo),
            catalogRepository = catalogRepo,
            learnedRulesRepository = rulesRepo,
            ioDispatcher = Dispatchers.Unconfined,
        )
        return vm to rulesRepo
    }

    @Test
    fun `ricerca mantiene cursore a fine testo con accent folding e pulsante Cancella ricerca`() {
        val (vm, _) = createViewModel()

        composeRule.setContent {
            TogoTheme(darkTheme = false) {
                LearnedRulesScreen(viewModel = vm, onBack = {})
            }
        }
        composeRule.waitForIdle()

        val searchNode = composeRule.onAllNodes(hasSetTextAction()).onFirst()
        searchNode.performTextInput("c")
        searchNode.performTextInput("a")
        searchNode.performTextInput("ffe")
        composeRule.waitForIdle()

        assertEquals("caffe", vm.searchQuery.value)
        val selection = searchNode.fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange]
        assertEquals(TextRange(5), selection)

        composeRule.onNodeWithText("caffè espresso").assertIsDisplayed()
        composeRule.onNodeWithText("miele bio").assertDoesNotExist()

        composeRule.onNodeWithContentDescription("Cancella ricerca")
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()

        assertEquals("", vm.searchQuery.value)
        composeRule.onNodeWithText("miele bio").assertExists()
    }

    @Test
    fun `editCategoryDialog mostra checkmark selezionato filtro categoria e categorie utente`() {
        val (vm, _) = createViewModel()

        composeRule.setContent {
            TogoTheme(darkTheme = false) {
                LearnedRulesScreen(viewModel = vm, onBack = {})
            }
        }
        composeRule.waitForIdle()

        // Apri dialog modifica categoria sulla prima regola
        composeRule.onNodeWithContentDescription("Modifica categoria per caffè espresso")
            .performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Modifica categoria").assertIsDisplayed()
        composeRule.onNodeWithText("Regola: caffè espresso").assertIsDisplayed()
        composeRule.onNode(isSelected()).assertIsSelected()

        // La categoria L3 definita dall'utente deve apparire ed essere filtrabile
        composeRule.onNodeWithText("Cerca categoria").performTextInput("dolcificanti")
        composeRule.waitForIdle()

        composeRule.onAllNodesWithText("Dispensa > Colazione > Dolcificanti custom").onFirst()
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Conferma").performClick()
        composeRule.waitForIdle()
    }

    private class FakeRulesRepo(initial: List<LearnedRule>) : LearnedRulesRepository {
        private val flow = MutableStateFlow(initial)
        override fun getAll(): Flow<List<LearnedRule>> = flow
        override suspend fun insert(rule: LearnedRule) { flow.value = flow.value + rule }
        override suspend fun update(rule: LearnedRule) {
            flow.value = flow.value.map { if (it.id == rule.id) rule else it }
        }
        override suspend fun delete(ruleId: String) {
            flow.value = flow.value.filterNot { it.id == ruleId }
        }
        override suspend fun getByExpression(expression: String): LearnedRule? =
            flow.value.firstOrNull { it.userExpression == expression }
        override suspend fun getById(ruleId: String): LearnedRule? =
            flow.value.firstOrNull { it.id == ruleId }
        override suspend fun getByExpressionAndProductId(expression: String, productId: Long): LearnedRule? =
            flow.value.firstOrNull { it.userExpression == expression && it.productId == productId }
        override suspend fun upsertAtomic(rule: LearnedRule): LearnedRule {
            update(rule)
            return rule
        }
    }

    private class FakeCatalogRepo(
        private val products: List<CanonicalProduct>,
        private val taxonomy: List<TaxonomyLevel>,
    ) : CatalogRepository {
        override fun search(query: String): Flow<List<CanonicalProduct>> = flowOf(products)
        override fun searchCategories(query: String): Flow<List<CatalogCategoryResult>> = flowOf(emptyList())
        override suspend fun getById(id: Long): CanonicalProduct? = products.firstOrNull { it.id == id }
        override fun getTaxonomy(): Flow<List<TaxonomyLevel>> = flowOf(taxonomy)
    }
}
