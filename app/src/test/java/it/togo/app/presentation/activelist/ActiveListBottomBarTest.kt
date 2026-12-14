package it.togo.app.presentation.activelist

import android.os.Looper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import it.togo.app.data.voice.AndroidVoiceRecognitionGateway
import it.togo.app.domain.model.ActionItem
import it.togo.app.domain.model.CanonicalProduct
import it.togo.app.domain.model.ShoppingItem
import it.togo.app.domain.model.StandardUnit
import it.togo.app.domain.model.TaxonomyLevel
import it.togo.app.domain.parser.VoiceCommandParser
import it.togo.app.domain.repository.CatalogRepository
import it.togo.app.domain.repository.ShoppingListRepository
import it.togo.app.domain.usecase.ResolveShoppingItemDuplicateUseCase
import it.togo.app.domain.usecase.ResolveVoiceProductUseCase
import it.togo.app.domain.voice.ConversationalVoiceGateway
import it.togo.app.domain.voice.TextToSpeechGateway
import it.togo.app.domain.voice.TextToSpeechState
import it.togo.app.domain.voice.VoiceDialogEngine
import it.togo.app.domain.voice.VoiceRecognitionResult
import it.togo.app.domain.voice.VoiceRecognitionState
import it.togo.app.presentation.voice.VoiceAssistantViewModel
import it.togo.app.ui.theme.TogoTheme
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@OptIn(ExperimentalTestApi::class)
class ActiveListBottomBarTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun waitForCondition(timeoutMillis: Long = 5_000, predicate: () -> Boolean) {
        composeTestRule.waitUntil(timeoutMillis = timeoutMillis) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            predicate()
        }
    }

    private val taxonomy = listOf(
        TaxonomyLevel.Level1(id = 1L, name = "Dispensa", sortOrder = 1),
        TaxonomyLevel.Level2(id = 2L, name = "Conserve", sortOrder = 1, level1Id = 1L),
        TaxonomyLevel.Level3(id = 3L, name = "Pesce in scatola", sortOrder = 1, level2Id = 2L),
    )

    private val products = (1L..10L).associateWith { id ->
        CanonicalProduct(id = id, name = "Prodotto $id", level3Id = 3L)
    }

    private fun sampleItems(count: Int): List<ShoppingItem> = (1..count).map { index ->
        ShoppingItem(
            id = "item-$index",
            productId = index.toLong(),
            productName = "Prodotto $index",
            quantity = 1.0,
            unit = StandardUnit.PIECE,
            isChecked = false,
            level3Id = 3L,
        )
    }

    @Test
    fun `bottom bar never overlaps bottom row or swipe delete button`() {
        val repo = InMemoryShoppingRepository(sampleItems(8))
        val viewModel = ActiveListViewModel(
            shoppingRepository = repo,
            catalogRepository = FakeCatalogRepository(taxonomy, products),
        )
        val assistantVm = createAssistantViewModel(repo)

        composeTestRule.setContent {
            TogoTheme(darkTheme = false) {
                Box(modifier = Modifier.size(width = 360.dp, height = 640.dp)) {
                    ActiveListScreen(
                        viewModel = viewModel,
                        voiceAssistantViewModel = assistantVm,
                        voiceGateway = AndroidVoiceRecognitionGateway(),
                        onEvent = viewModel::onEvent,
                    )
                }
            }
        }

        waitForCondition {
            composeTestRule.onAllNodesWithTag("item_row").fetchSemanticsNodes().isNotEmpty()
        }

        val bottomBarBounds = composeTestRule
            .onNodeWithTag("active_list_bottom_bar")
            .assertIsDisplayed()
            .fetchSemanticsNode()
            .boundsInRoot
        val shoppingPageBounds = composeTestRule
            .onNodeWithTag("shopping_page")
            .fetchSemanticsNode()
            .boundsInRoot

        assertTrue(
            "La pagina spesa (${shoppingPageBounds.bottom}) deve fermarsi sopra la bottom bar (${bottomBarBounds.top})",
            shoppingPageBounds.bottom <= bottomBarBounds.top + 1f,
        )

        val visibleRows = composeTestRule.onAllNodesWithTag("item_row").fetchSemanticsNodes()
        val lowestVisibleRow = visibleRows.maxBy { it.boundsInRoot.bottom }
        val lowestName = lowestVisibleRow.children
            .flatMap { listOf(it) + it.children }
            .firstNotNullOf { node ->
                node.config.getOrNull(SemanticsProperties.Text)
                    ?.firstOrNull()
                    ?.text
                    ?.takeIf { it.startsWith("Prodotto ") }
            }

        assertTrue(
            "Anche la riga più in basso (${lowestVisibleRow.boundsInRoot.bottom}) deve restare sopra la bottom bar (${bottomBarBounds.top})",
            lowestVisibleRow.boundsInRoot.bottom <= bottomBarBounds.top + 1f,
        )

        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.onNodeWithText(lowestName).performTouchInput { swipeLeft() }
        composeTestRule.mainClock.advanceTimeBy(250)
        composeTestRule.waitForIdle()

        val deleteNode = composeTestRule.onNodeWithContentDescription("Elimina $lowestName")
        deleteNode.assertIsDisplayed()
        val deleteBounds = deleteNode.fetchSemanticsNode().boundsInRoot
        assertTrue(
            "L'icona cestino (${deleteBounds.bottom}) non deve sovrapporsi alla bottom bar (${bottomBarBounds.top})",
            deleteBounds.bottom <= bottomBarBounds.top + 1f,
        )

        deleteNode.performTouchInput { click() }
        composeTestRule.mainClock.autoAdvance = true
        waitForCondition {
            viewModel.uiState.value.activeCount == 7
        }
    }

    @Test
    fun `delete snackbar sits directly above bottom bar with horizontal inset and undo works`() {
        val repo = InMemoryShoppingRepository(sampleItems(6))
        val viewModel = ActiveListViewModel(
            shoppingRepository = repo,
            catalogRepository = FakeCatalogRepository(taxonomy, products),
        )
        val assistantVm = createAssistantViewModel(repo)
        var densityPxPerDp = 1f

        composeTestRule.setContent {
            densityPxPerDp = LocalDensity.current.density
            TogoTheme(darkTheme = false) {
                Box(modifier = Modifier.size(width = 360.dp, height = 640.dp)) {
                    ActiveListScreen(
                        viewModel = viewModel,
                        voiceAssistantViewModel = assistantVm,
                        voiceGateway = AndroidVoiceRecognitionGateway(),
                        onEvent = viewModel::onEvent,
                    )
                }
            }
        }

        waitForCondition {
            viewModel.uiState.value.activeCount == 6
        }

        composeTestRule.runOnIdle {
            viewModel.onEvent(UiEvent.DeleteItem("item-1"))
        }

        waitForCondition {
            composeTestRule.onAllNodesWithText("Voce eliminata").fetchSemanticsNodes().isNotEmpty()
        }

        val bottomBarBounds = composeTestRule
            .onNodeWithTag("active_list_bottom_bar")
            .fetchSemanticsNode()
            .boundsInRoot
        val snackbarBounds = composeTestRule
            .onNodeWithTag("active_list_snackbar")
            .assertIsDisplayed()
            .fetchSemanticsNode()
            .boundsInRoot

        val maxGapPx = 24f * densityPxPerDp
        val actualGap = bottomBarBounds.top - snackbarBounds.bottom
        assertTrue(
            "Lo Snackbar deve restare sopra e vicino alla bottom bar (gap=$actualGap px, max=$maxGapPx px)",
            actualGap in -1f..maxGapPx,
        )
        val rootWidthPx = 360f * densityPxPerDp
        assertTrue(
            "Lo Snackbar deve avere margine laterale sinistro/destro (left=${snackbarBounds.left}, right=${snackbarBounds.right}, width=$rootWidthPx)",
            snackbarBounds.left > 1f && snackbarBounds.right < rootWidthPx - 1f,
        )

        composeTestRule.onNodeWithText("Annulla").performClick()
        waitForCondition {
            viewModel.uiState.value.activeCount == 6
        }
    }

    @Test
    fun `bottom bar adapts contextually between shopping and actions keeping 48dp targets`() {
        val repo = InMemoryShoppingRepository(sampleItems(1))
        val viewModel = ActiveListViewModel(
            shoppingRepository = repo,
            catalogRepository = FakeCatalogRepository(taxonomy, products),
        )
        val assistantVm = createAssistantViewModel(repo)

        composeTestRule.setContent {
            TogoTheme(darkTheme = false) {
                ActiveListScreen(
                    viewModel = viewModel,
                    voiceAssistantViewModel = assistantVm,
                    voiceGateway = AndroidVoiceRecognitionGateway(),
                    onEvent = viewModel::onEvent,
                )
            }
        }

        composeTestRule.onNodeWithContentDescription("Aggiungi voce")
            .assertIsDisplayed()
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
        composeTestRule.onNodeWithContentDescription("Aggiungi prodotto con la voce. Pulsante.")
            .assertIsDisplayed()
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
        composeTestRule.onNodeWithContentDescription("Aggiungi azione").assertDoesNotExist()

        composeTestRule.onNodeWithContentDescription("Vai a Da fare").performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            viewModel.uiState.value.currentPage == ActiveListPage.ACTIONS
        }

        composeTestRule.onNodeWithContentDescription("Aggiungi azione")
            .assertIsDisplayed()
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
        composeTestRule.onNodeWithContentDescription("Aggiungi voce").assertDoesNotExist()
        composeTestRule.onNodeWithContentDescription("Aggiungi prodotto con la voce. Pulsante.")
            .assertDoesNotExist()
    }

    @Test
    fun `bottom bar supports dark mode and max fontScale 2_0 keeping 48dp touch targets`() {
        val repo = InMemoryShoppingRepository(sampleItems(2))
        val viewModel = ActiveListViewModel(
            shoppingRepository = repo,
            catalogRepository = FakeCatalogRepository(taxonomy, products),
        )
        val assistantVm = createAssistantViewModel(repo)

        composeTestRule.setContent {
            val base = LocalDensity.current
            androidx.compose.runtime.CompositionLocalProvider(
                LocalDensity provides Density(density = base.density, fontScale = 2.0f),
            ) {
                TogoTheme(darkTheme = true) {
                    Box(modifier = Modifier.size(width = 360.dp, height = 640.dp)) {
                        ActiveListScreen(
                            viewModel = viewModel,
                            voiceAssistantViewModel = assistantVm,
                            voiceGateway = AndroidVoiceRecognitionGateway(),
                            onEvent = viewModel::onEvent,
                        )
                    }
                }
            }
        }

        composeTestRule.onNodeWithTag("active_list_bottom_bar").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Aggiungi voce")
            .assertIsDisplayed()
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
        composeTestRule.onNodeWithContentDescription("Aggiungi prodotto con la voce. Pulsante.")
            .assertIsDisplayed()
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
        assertEquals(ActiveListPage.SHOPPING, viewModel.uiState.value.currentPage)
    }

    private class InMemoryShoppingRepository(
        initialItems: List<ShoppingItem>,
    ) : ShoppingListRepository {
        private val itemsFlow = MutableStateFlow(initialItems)

        override fun getActions(): Flow<List<ActionItem>> = flowOf(emptyList())
        override fun getAllItems(): Flow<List<ShoppingItem>> = itemsFlow
        override fun getActiveItems(): Flow<List<ShoppingItem>> =
            itemsFlow.map { list -> list.filter { !it.isChecked } }
        override fun getCheckedItems(): Flow<List<ShoppingItem>> =
            itemsFlow.map { list -> list.filter { it.isChecked } }

        override suspend fun insert(item: ShoppingItem) {
            itemsFlow.value = itemsFlow.value.filterNot { it.id == item.id } + item
        }

        override suspend fun update(item: ShoppingItem) {
            itemsFlow.value = itemsFlow.value.map { if (it.id == item.id) item else it }
        }

        override suspend fun delete(itemId: String) {
            itemsFlow.value = itemsFlow.value.filterNot { it.id == itemId }
        }

        override suspend fun getByProductId(productId: Long): ShoppingItem? =
            itemsFlow.value.firstOrNull { it.productId == productId }

        override suspend fun checkout(checkedItemIds: List<String>): Boolean = true
    }

    private class FakeCatalogRepository(
        private val taxonomy: List<TaxonomyLevel>,
        private val products: Map<Long, CanonicalProduct>,
    ) : CatalogRepository {
        override fun search(query: String): Flow<List<CanonicalProduct>> =
            flowOf(products.values.filter { it.name.contains(query, ignoreCase = true) })

        override suspend fun getById(id: Long): CanonicalProduct? = products[id]
        override fun getTaxonomy(): Flow<List<TaxonomyLevel>> = flowOf(taxonomy)
    }

    private fun createAssistantViewModel(repo: ShoppingListRepository): VoiceAssistantViewModel {
        val catalogRepo = FakeCatalogRepository(taxonomy, products)
        val engine = VoiceDialogEngine(
            commandParser = VoiceCommandParser(),
            resolveVoiceProductUseCase = ResolveVoiceProductUseCase(catalogRepo),
            resolveDuplicateUseCase = ResolveShoppingItemDuplicateUseCase(repo),
        )
        return VoiceAssistantViewModel(
            dialogEngine = engine,
            ttsGateway = FakeTtsGateway(),
            voiceGateway = FakeVoiceGateway(),
            antiEchoDelayMs = 0L,
            postSaveCloseDelayMs = 0L,
        )
    }

    private class FakeTtsGateway : TextToSpeechGateway {
        override val state: StateFlow<TextToSpeechState> = MutableStateFlow(TextToSpeechState())
        override suspend fun speak(text: String): Boolean = true
        override fun stop() = Unit
        override fun setMuted(muted: Boolean) = Unit
        override fun shutdown() = Unit
    }

    private class FakeVoiceGateway : ConversationalVoiceGateway {
        private val _state = MutableStateFlow<VoiceRecognitionState>(VoiceRecognitionState.Idle)
        override val state: StateFlow<VoiceRecognitionState> = _state
        override val partialText: StateFlow<String> = MutableStateFlow("")
        override val rmsLevel: StateFlow<Float> = MutableStateFlow(0f)
        override val isUsingFallback: StateFlow<Boolean> = MutableStateFlow(false)
        override val lastRecognitionResult: StateFlow<VoiceRecognitionResult?> = MutableStateFlow(null)

        override suspend fun startListening() {
            _state.value = VoiceRecognitionState.Listening
        }

        override suspend fun startListeningWithAntiEcho(antiEchoDelayMs: Long) {
            startListening()
        }

        override fun stopListening() {
            _state.value = VoiceRecognitionState.Idle
        }

        override fun reset() {
            _state.value = VoiceRecognitionState.Idle
        }

        override fun destroy() = Unit
    }
}
