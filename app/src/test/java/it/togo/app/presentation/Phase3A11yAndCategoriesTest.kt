package it.togo.app.presentation

import android.content.Context
import android.content.Intent
import android.os.Looper
import android.os.Vibrator
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import it.togo.app.data.voice.AndroidVoiceRecognitionGateway
import it.togo.app.domain.model.ActionItem
import it.togo.app.domain.model.ActionScope
import it.togo.app.domain.model.ActionUrgency
import it.togo.app.domain.model.CanonicalProduct
import it.togo.app.domain.model.DeleteUserLevel3Result
import it.togo.app.domain.model.HistoricalItem
import it.togo.app.domain.model.RenameUserAttributeResult
import it.togo.app.domain.model.RenameUserLevel3Result
import it.togo.app.domain.model.ShoppingItem
import it.togo.app.domain.model.StandardUnit
import it.togo.app.domain.model.TaxonomyLevel
import it.togo.app.domain.model.UserAttribute
import it.togo.app.domain.model.UserAttributeType
import it.togo.app.domain.parser.VoiceCommandParser
import it.togo.app.domain.repository.CatalogRepository
import it.togo.app.domain.repository.HistoryRepository
import it.togo.app.domain.repository.ShoppingListRepository
import it.togo.app.domain.repository.UserAttributeRepository
import it.togo.app.domain.usecase.ResolveShoppingItemDuplicateUseCase
import it.togo.app.domain.usecase.ResolveVoiceProductUseCase
import it.togo.app.domain.voice.ConversationalVoiceGateway
import it.togo.app.domain.voice.TextToSpeechGateway
import it.togo.app.domain.voice.TextToSpeechState
import it.togo.app.domain.voice.VoiceDialogEngine
import it.togo.app.domain.voice.VoiceRecognitionResult
import it.togo.app.domain.voice.VoiceRecognitionState
import it.togo.app.presentation.activelist.ActionRow
import it.togo.app.presentation.activelist.ActionsPage
import it.togo.app.presentation.activelist.ActiveListHeader
import it.togo.app.presentation.activelist.ActiveListPage
import it.togo.app.presentation.activelist.ActiveListScreen
import it.togo.app.presentation.activelist.ActiveListUiState
import it.togo.app.presentation.activelist.ActiveListViewModel
import it.togo.app.presentation.activelist.ConcludeActionsDialog
import it.togo.app.presentation.activelist.ItemRow
import it.togo.app.presentation.activelist.PagerSwipeDirection
import it.togo.app.presentation.activelist.ShareSelection
import it.togo.app.presentation.activelist.ShareSelectionDialog
import it.togo.app.presentation.activelist.rememberPagerSwipeModifier
import it.togo.app.presentation.history.HistoryScreen
import it.togo.app.presentation.history.HistoryViewModel
import it.togo.app.presentation.settings.AboutScreen
import it.togo.app.presentation.settings.SettingsScreen
import it.togo.app.presentation.settings.UserCategoriesScreen
import it.togo.app.presentation.settings.UserDataViewModel
import it.togo.app.presentation.voice.VoiceAssistantViewModel
import it.togo.app.ui.theme.TogoTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Phase3A11yAndCategoriesTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `ItemRow and ActionRow expose TalkBack Elimina custom action only when active and ActionRow removes duplicate announcement`() {
        var deletedItem = 0
        var deletedAction = 0
        val activeItem = ShoppingItem(productId = 1L, quantity = 2.0, unit = StandardUnit.PIECE)
        val checkedItem = activeItem.copy(id = "c1", isChecked = true)
        val activeAction = ActionItem(text = "Chiamare papà", scope = ActionScope.CASA)

        composeTestRule.setContent {
            TogoTheme(darkTheme = false) {
                androidx.compose.foundation.layout.Column {
                    ItemRow(
                        item = activeItem,
                        productName = "Mozzarella",
                        categoryLabel = "Latticini",
                        onCheckChange = {},
                        onClick = {},
                        onDelete = { deletedItem++ },
                    )
                    ItemRow(
                        item = checkedItem,
                        productName = "Burro",
                        categoryLabel = "Latticini",
                        rowActionDescription = null,
                        onCheckChange = {},
                        onClick = {},
                        onDelete = { deletedItem++ },
                    )
                    ActionRow(
                        action = activeAction,
                        onCheckChange = {},
                        onClick = {},
                        onDelete = { deletedAction++ },
                    )
                }
            }
        }

        val itemNode = composeTestRule.onNodeWithContentDescription(
            "Mozzarella, 2 pezzi, Latticini, non selezionato. Doppio tocco per modificare."
        )
        val itemActions = itemNode.fetchSemanticsNode().config.getOrNull(SemanticsActions.CustomActions)
        assertNotNull(itemActions)
        assertTrue(itemActions!!.any { it.label == "Elimina" })
        itemActions.first { it.label == "Elimina" }.action()
        assertEquals(1, deletedItem)

        val checkedNode = composeTestRule.onNodeWithContentDescription("Burro, 2 pezzi, Latticini, selezionato.")
        val checkedActions = checkedNode.fetchSemanticsNode().config.getOrNull(SemanticsActions.CustomActions)
        assertTrue(checkedActions.isNullOrEmpty())

        val actionNode = composeTestRule.onNode(
            SemanticsMatcher("action_row_clean_desc") { node ->
                val desc = node.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ") ?: ""
                desc.contains("Chiamare papà") &&
                    desc.contains("Doppio tocco per modificare.") &&
                    !desc.contains("Tocca due volte") &&
                    !desc.contains("Azione disponibile: Elimina.")
            }
        )
        val actionCustomActions = actionNode.fetchSemanticsNode().config.getOrNull(SemanticsActions.CustomActions)
        assertNotNull(actionCustomActions)
        assertTrue(actionCustomActions!!.any { it.label == "Elimina" })
        actionCustomActions.first { it.label == "Elimina" }.action()
        assertEquals(1, deletedAction)
    }

    @Test
    fun `ShareSelectionDialog uses question title 48dp targets and saveable selection`() {
        val restorationTester = StateRestorationTester(composeTestRule)
        restorationTester.setContent {
            TogoTheme(darkTheme = false) {
                ShareSelectionDialog(
                    page = ActiveListPage.SHOPPING,
                    shoppingCount = 2,
                    actionsCount = 3,
                    onDismiss = {},
                    onShare = {},
                )
            }
        }

        composeTestRule.onNodeWithText("Cosa vuoi condividere?").assertIsDisplayed()
        composeTestRule.onNodeWithText("Solo spesa (2)").assertHeightIsAtLeast(48.dp)
        composeTestRule.onNodeWithText("Entrambe (5)").performClick().assertIsSelected()

        restorationTester.emulateSavedInstanceStateRestore()

        composeTestRule.onNodeWithText("Entrambe (5)").assertIsSelected()
    }

    @Test
    fun `directional pager swipe rejects wrong direction and accepts valid page transition`() {
        var swipes = 0
        val direction = androidx.compose.runtime.mutableStateOf(PagerSwipeDirection.LEFT)

        composeTestRule.setContent {
            TogoTheme(darkTheme = false) {
                Box(modifier = Modifier.width(300.dp)) {
                    ActionsPage(
                        uiState = ActiveListUiState(),
                        pagerSwipeModifier = rememberPagerSwipeModifier(direction = direction.value) { swipes++ },
                        onEvent = {},
                        onEditAction = {},
                    )
                }
            }
        }

        // In PagerSwipeDirection.LEFT (Spesa -> Da fare), swipeRight is ignored
        composeTestRule.onNodeWithTag("actions_page").performTouchInput { swipeRight() }
        composeTestRule.waitForIdle()
        assertEquals(0, swipes)

        // swipeLeft triggers transition
        composeTestRule.onNodeWithTag("actions_page").performTouchInput { swipeLeft() }
        composeTestRule.waitForIdle()
        assertEquals(1, swipes)

        // In PagerSwipeDirection.RIGHT (Da fare -> Spesa), swipeLeft is ignored, swipeRight triggers
        composeTestRule.runOnIdle { direction.value = PagerSwipeDirection.RIGHT }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("actions_page").performTouchInput { swipeLeft() }
        composeTestRule.waitForIdle()
        assertEquals(1, swipes)

        composeTestRule.onNodeWithTag("actions_page").performTouchInput { swipeRight() }
        composeTestRule.waitForIdle()
        assertEquals(2, swipes)
    }

    @Test
    fun `ActiveListHeader and ActionsPage headers expose heading semantics and fit narrow width`() {
        composeTestRule.setContent {
            TogoTheme(darkTheme = false) {
                CompositionLocalProvider(LocalDensity provides Density(density = 1f, fontScale = 1.5f)) {
                    Box(modifier = Modifier.width(280.dp)) {
                        androidx.compose.foundation.layout.Column {
                            ActiveListHeader(
                                page = ActiveListPage.SHOPPING,
                                activeCount = 12,
                                activeActionsCount = 4,
                                swipeModifier = Modifier,
                                onEvent = {},
                                onShare = {},
                            )
                            ActionsPage(
                                uiState = ActiveListUiState(
                                    actions = listOf(ActionItem(text = "Comprare pile", scope = ActionScope.CASA)),
                                ),
                                pagerSwipeModifier = Modifier,
                                onEvent = {},
                                onEditAction = {},
                            )
                        }
                    }
                }
            }
        }

        composeTestRule
            .onNode(hasText("Spesa (12)") and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
            .assertIsDisplayed()
        composeTestRule
            .onNodeWithTag("action_scope_header_CASA")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
    }

    @Test
    fun `ConcludeActionsDialog triggers 15ms haptic feedback on confirm`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        shadowOf(vibrator).setHasVibrator(true)

        var confirmed = 0
        composeTestRule.setContent {
            TogoTheme(darkTheme = false) {
                ConcludeActionsDialog(
                    count = 2,
                    onConfirm = { confirmed++ },
                    onDismiss = {},
                )
            }
        }

        composeTestRule.onNodeWithTag("conclude_actions_confirm_button").performClick()
        assertEquals(1, confirmed)
        assertTrue(shadowOf(vibrator).milliseconds >= 15L)
    }

    @Test
    fun `HistoryViewModel increments snackbarId on repeated messages and HistoryScreen adds explicit + label`() {
        val items = listOf(
            HistoricalItem(
                id = "h1",
                productId = 1L,
                lastQuantity = 1.0,
                lastUnit = StandardUnit.PIECE,
                purchasedAt = 1000L,
                productName = "Pane integrale",
            )
        )
        val vm = HistoryViewModel(
            historyRepository = object : HistoryRepository {
                override fun getAll(): Flow<List<HistoricalItem>> = flowOf(items)
                override suspend fun insert(item: HistoricalItem) = Unit
                override suspend fun upsertHistorical(item: HistoricalItem) = Unit
                override suspend fun getByProductId(productId: Long): HistoricalItem? = items.first()
            },
            catalogRepository = object : CatalogRepository {
                override fun search(query: String) = flowOf(emptyList<CanonicalProduct>())
                override suspend fun getById(id: Long): CanonicalProduct? = null
                override fun getTaxonomy() = flowOf(emptyList<TaxonomyLevel>())
            },
            shoppingListRepository = object : ShoppingListRepository {
                override fun getAllItems() = flowOf(emptyList<ShoppingItem>())
                override fun getActiveItems() = flowOf(emptyList<ShoppingItem>())
                override fun getCheckedItems() = flowOf(emptyList<ShoppingItem>())
                override suspend fun insert(item: ShoppingItem) = Unit
                override suspend fun update(item: ShoppingItem) = Unit
                override suspend fun delete(itemId: String) = Unit
                override suspend fun getByProductId(productId: Long): ShoppingItem? = null
                override suspend fun checkout(checkedItemIds: List<String>) = true
            },
            ioDispatcher = Dispatchers.Unconfined,
        )

        vm.showSnackbar("Già nella lista")
        val firstId = vm.uiState.value.snackbarId
        vm.clearSnackbar()
        vm.showSnackbar("Già nella lista")
        val secondId = vm.uiState.value.snackbarId
        assertTrue("snackbarId deve incrementare su messaggi consecutivi", secondId > firstId)

        composeTestRule.setContent {
            TogoTheme(darkTheme = false) {
                HistoryScreen(viewModel = vm, onBack = {})
            }
        }
        composeTestRule.waitUntil(3_000) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            composeTestRule.onAllNodesWithText("Pane integrale").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithContentDescription("Aggiungi Pane integrale alla lista").assertIsDisplayed()
    }

    @Test
    fun `AboutScreen documents online speech service and Cose da fare`() {
        composeTestRule.setContent {
            TogoTheme(darkTheme = false) {
                AboutScreen(onBack = {})
            }
        }

        composeTestRule.onNodeWithText("Lista della spesa e cose da fare, semplici e locali.")
            .assertIsDisplayed()
        composeTestRule.onNode(SemanticsMatcher("speech_disclosure") { node ->
            val texts = node.config.getOrNull(SemanticsProperties.Text) ?: emptyList()
            texts.any { it.text.contains("servizio di sistema Android") && it.text.contains("online") }
        }).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `Settings and UserCategoriesScreen rename and cascade-delete user Level 3 categories`() {
        val taxonomy = listOf(
            TaxonomyLevel.Level1(1L, "Alimentari", 1),
            TaxonomyLevel.Level2(2L, "Bevande", 1, 1L),
            TaxonomyLevel.Level3(10L, "Kefir", 1, 2L, isUserDefined = true),
        )
        val userL3Flow = MutableStateFlow(listOf(TaxonomyLevel.Level3(10L, "Kefir", 1, 2L, isUserDefined = true)))
        var productCount = 1
        var deletedCascade = false
        val catalogRepo = object : CatalogRepository {
            override fun search(query: String) = flowOf(emptyList<CanonicalProduct>())
            override suspend fun getById(id: Long): CanonicalProduct? = null
            override fun getTaxonomy() = flowOf(taxonomy)
            override fun observeUserLevel3(): Flow<List<TaxonomyLevel.Level3>> = userL3Flow
            override suspend fun renameUserLevel3(id: Long, newName: String): RenameUserLevel3Result {
                if (newName.equals("Duplicato", ignoreCase = true)) {
                    return RenameUserLevel3Result.Duplicate(TaxonomyLevel.Level3(99L, "Duplicato", 2, 2L, true))
                }
                val updated = userL3Flow.value.first().copy(name = newName)
                userL3Flow.value = listOf(updated)
                return RenameUserLevel3Result.Renamed(updated)
            }

            override suspend fun deleteUserLevel3(id: Long, deleteProducts: Boolean): DeleteUserLevel3Result {
                return if (!deleteProducts && productCount > 0) {
                    DeleteUserLevel3Result.InUse(productCount)
                } else {
                    deletedCascade = true
                    productCount = 0
                    userL3Flow.value = emptyList()
                    DeleteUserLevel3Result.Deleted
                }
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
                SettingsScreen(
                    onOpenLearnedRules = {},
                    onOpenAbout = {},
                    onBack = {},
                    userDataViewModel = vm,
                )
            }
        }

        composeTestRule.onNodeWithText("Le mie categorie").assertIsDisplayed().performClick()
        composeTestRule.waitUntil(3_000) {
            composeTestRule.onAllNodesWithText("Kefir").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText("Alimentari › Bevande").assertIsDisplayed()

        // Rinomina con errore duplicato poi rinomina valida
        composeTestRule.onNodeWithContentDescription("Rinomina Kefir").performClick()
        composeTestRule.onNodeWithTag("rename_category_dialog").assertIsDisplayed()
        composeTestRule.onNode(androidx.compose.ui.test.hasSetTextAction())
            .performTextReplacement("Duplicato")
        composeTestRule.onNodeWithText("Salva").performClick()
        composeTestRule.waitUntil(3_000) {
            composeTestRule.onAllNodesWithText("«Duplicato» esiste già").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNode(androidx.compose.ui.test.hasSetTextAction())
            .performTextReplacement("Kefir naturale")
        composeTestRule.onNodeWithText("Salva").performClick()
        composeTestRule.waitUntil(3_000) {
            composeTestRule.onAllNodesWithText("Kefir naturale").fetchSemanticsNodes().isNotEmpty()
        }

        // Elimina categoria con prodotti -> modale di conferma secondaria -> Elimina tutto
        composeTestRule.onNodeWithContentDescription("Elimina Kefir naturale").performClick()
        composeTestRule.onNodeWithText("Elimina").performClick()
        composeTestRule.waitUntil(3_000) {
            composeTestRule.onAllNodesWithText("Categoria non vuota").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText("Elimina tutto").performClick()
        composeTestRule.waitUntil(3_000) { deletedCascade }
        assertTrue(userL3Flow.value.isEmpty())
    }
}
