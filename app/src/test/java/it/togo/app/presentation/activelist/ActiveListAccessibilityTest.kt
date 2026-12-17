package it.togo.app.presentation.activelist

import android.Manifest
import android.content.Intent
import android.provider.Settings
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.input.key.Key
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import it.togo.app.AppNavigator
import it.togo.app.data.voice.AndroidVoiceRecognitionGateway
import it.togo.app.domain.model.ActionItem
import it.togo.app.domain.model.ActionScope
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
import it.togo.app.domain.voice.ErrorCode
import it.togo.app.domain.voice.TextToSpeechGateway
import it.togo.app.domain.voice.TextToSpeechState
import it.togo.app.domain.voice.VoiceDialogEngine
import it.togo.app.domain.voice.VoiceRecognitionResult
import it.togo.app.domain.voice.VoiceRecognitionState
import it.togo.app.presentation.settings.SettingsScreen
import it.togo.app.presentation.voice.VoiceAssistantViewModel
import it.togo.app.ui.theme.TogoTheme
import it.togo.app.ui.theme.componentTokens
import it.togo.app.ui.theme.togoColors
import it.togo.app.ui.theme.togoSpacing
import it.togo.app.ui.theme.togoTypography
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowToast
import org.robolectric.annotation.Config
import org.robolectric.RobolectricTestRunner

/**
 * Test JVM (Robolectric) per le semantiche TalkBack della Lista Attiva (Story 6.1).
 *
 * Copre righe prodotto, checkbox, sezione "Presi", App Bar/FAB, callback e la
 * mappatura reale prodotti/tassonomia del ViewModel.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@OptIn(ExperimentalTestApi::class)
class ActiveListAccessibilityTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val uncheckedItem = ShoppingItem(
        productId = 1L,
        quantity = 2.0,
        unit = StandardUnit.PIECE,
        isChecked = false,
    )

    private val checkedItem = ShoppingItem(
        productId = 1L,
        quantity = 2.0,
        unit = StandardUnit.PIECE,
        isChecked = true,
    )

    @Test
    fun `active row announces name quantity category and state`() {
        composeTestRule.setContent {
            TogoTheme(darkTheme = false) {
                ItemRow(
                    item = uncheckedItem,
                    productName = "Mozzarella",
                    categoryLabel = "Latticini, Formaggi, Mozzarella",
                    onCheckChange = {},
                    onClick = {},
                    onDelete = {},
                )
            }
        }

        composeTestRule.onNodeWithText("Mozzarella").assertExists()
        composeTestRule.onNodeWithText("2 pz").assertExists()
        composeTestRule
            .onNodeWithContentDescription(
                "Mozzarella, 2 pezzi, Latticini, Formaggi, Mozzarella, non selezionato. Doppio tocco per modificare."
            )
            .assertExists()
    }

    @Test
    fun `checked row announces checked state and uncheck action`() {
        composeTestRule.setContent {
            TogoTheme(darkTheme = false) {
                ItemRow(
                    item = checkedItem,
                    productName = "Mozzarella",
                    categoryLabel = "Latticini, Formaggi, Mozzarella",
                    rowActionDescription = null,
                    onCheckChange = {},
                    onClick = {},
                    onDelete = {},
                )
            }
        }

        composeTestRule
            .onNodeWithContentDescription(
                "Mozzarella, 2 pezzi, Latticini, Formaggi, Mozzarella, selezionato."
            )
            .assertExists()
        composeTestRule
            .onNodeWithContentDescription("Deseleziona Mozzarella.")
            .assertExists()
            .assertIsOn()
            .assertHasClickAction()
            .assert(
                SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox)
            )
            .assert(
                SemanticsMatcher.expectValue(
                    SemanticsProperties.StateDescription,
                    "selezionata",
                )
            )
    }

    @Test
    fun `checkbox is a toggleable control that invokes onCheckedChange only`() {
        var checked: Boolean? = null
        var rowClicked = false

        composeTestRule.setContent {
            TogoTheme(darkTheme = false) {
                ItemRow(
                    item = uncheckedItem,
                    productName = "Mozzarella",
                    categoryLabel = "Latticini",
                    onCheckChange = { checked = it },
                    onClick = { rowClicked = true },
                    onDelete = {},
                )
            }
        }

        composeTestRule
            .onNodeWithContentDescription("Spunta Mozzarella.")
            .assertExists()
            .assertIsOff()
            .assertHasClickAction()
            .assert(
                SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox)
            )
            .assert(
                SemanticsMatcher.expectValue(
                    SemanticsProperties.StateDescription,
                    "non selezionata",
                )
            )
            .performClick()

        assertEquals(true, checked)
        assertFalse("il tap sulla checkbox non deve aprire la modifica", rowClicked)
    }

    @Test
    fun `row tap invokes edit callback only`() {
        var checked: Boolean? = null
        var rowClicked = false

        composeTestRule.setContent {
            TogoTheme(darkTheme = false) {
                ItemRow(
                    item = uncheckedItem,
                    productName = "Mozzarella",
                    categoryLabel = "Latticini",
                    onCheckChange = { checked = it },
                    onClick = { rowClicked = true },
                    onDelete = {},
                )
            }
        }

        composeTestRule
            .onNodeWithContentDescription(
                "Mozzarella, 2 pezzi, Latticini, non selezionato. Doppio tocco per modificare."
            )
            .performClick()

        assertTrue("il tap sulla riga deve aprire la modifica", rowClicked)
        assertEquals(null, checked)
    }

    @Test
    fun `checked presi row is not clickable but checkbox still toggles`() {
        composeTestRule.setContent {
            TogoTheme(darkTheme = false) {
                ItemRow(
                    item = checkedItem,
                    productName = "Mozzarella",
                    categoryLabel = "Latticini, Formaggi, Mozzarella",
                    rowActionDescription = null,
                    onCheckChange = {},
                    onClick = {},
                    onDelete = {},
                )
            }
        }

        composeTestRule
            .onNodeWithContentDescription(
                "Mozzarella, 2 pezzi, Latticini, Formaggi, Mozzarella, selezionato."
            )
            .assertExists()
            .assertHasNoClickAction()

        composeTestRule
            .onNodeWithContentDescription("Deseleziona Mozzarella.")
            .assertHasClickAction()
    }

    @Test
    fun `category fallback is never empty`() {
        composeTestRule.setContent {
            TogoTheme(darkTheme = false) {
                ItemRow(
                    item = uncheckedItem,
                    productName = "Mozzarella",
                    categoryLabel = null,
                    onCheckChange = {},
                    onClick = {},
                    onDelete = {},
                )
            }
        }

        composeTestRule
            .onNodeWithContentDescription(
                "Mozzarella, 2 pezzi, Categoria non assegnata, non selezionato. Doppio tocco per modificare."
            )
            .assertExists()
    }

    @Test
    fun `level 1 header collapses and expands keeping active item count`() {
        val item = ShoppingItem(
            productId = 1L,
            quantity = 2.0,
            unit = StandardUnit.PIECE,
        )
        val group = CategoryGroup(
            level1 = TaxonomyLevel.Level1(id = 1L, name = "Latticini", sortOrder = 1),
            level2Groups = listOf(
                Level2Group(
                    level2 = TaxonomyLevel.Level2(
                        id = 2L,
                        name = "Formaggi",
                        sortOrder = 1,
                        level1Id = 1L,
                    ),
                    level3Groups = listOf(
                        Level3Group(
                            level3 = TaxonomyLevel.Level3(
                                id = 3L,
                                name = "Mozzarella",
                                sortOrder = 1,
                                level2Id = 2L,
                            ),
                            items = listOf(item),
                        )
                    ),
                )
            ),
        )

        composeTestRule.setContent {
            TogoTheme(darkTheme = false) {
                CategorySection(
                    group = group,
                    productNames = mapOf(1L to "Mozzarella"),
                    categoryLabels = mapOf(1L to "Latticini, Formaggi, Mozzarella"),
                    onCheckOff = { _, _ -> },
                    onEdit = {},
                    onDelete = {},
                    colors = togoColors(),
                    typography = togoTypography(),
                    spacing = togoSpacing(),
                    tokens = componentTokens(),
                )
            }
        }

        val expandedDescription = "Latticini, 1 voce. Doppio tocco per collassare."
        composeTestRule
            .onNodeWithContentDescription(expandedDescription)
            .assertExists()
            .assertHasClickAction()
            .assert(
                SemanticsMatcher.expectValue(
                    SemanticsProperties.StateDescription,
                    "espansa",
                )
            )
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))

        composeTestRule.onNodeWithText("LATTICINI").assertExists()
        composeTestRule.onNodeWithText("FORMAGGI")
            .assertExists()
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        composeTestRule.onNodeWithText("Mozzarella").assertExists()
        // Un badge per il totale Level1 e uno per il totale Level2.
        composeTestRule.onAllNodesWithText("1").assertCountEquals(2)

        composeTestRule.onNodeWithContentDescription(expandedDescription).performClick()

        composeTestRule
            .onNodeWithContentDescription("Latticini, 1 voce. Doppio tocco per espandere.")
            .assertExists()
            .assert(
                SemanticsMatcher.expectValue(
                    SemanticsProperties.StateDescription,
                    "collassata",
                )
            )
        composeTestRule.onNodeWithText("LATTICINI").assertExists()
        composeTestRule.onNodeWithText("FORMAGGI").assertDoesNotExist()
        composeTestRule.onNodeWithText("Mozzarella").assertDoesNotExist()
        // Il totale Level1 resta visibile; quello Level2 è nascosto.
        composeTestRule.onAllNodesWithText("1").assertCountEquals(1)

        composeTestRule
            .onNodeWithContentDescription("Latticini, 1 voce. Doppio tocco per espandere.")
            .performClick()
        composeTestRule.onNodeWithText("FORMAGGI").assertExists()
        composeTestRule.onNodeWithText("Mozzarella").assertExists()
    }

    @Test
    fun `presi header announces count and expanded state and toggles`() {
        composeTestRule.setContent {
            TogoTheme(darkTheme = false) {
                PresiSection(
                    items = listOf(checkedItem),
                    productNames = mapOf(1L to "Mozzarella"),
                    categoryLabels = mapOf(1L to "Latticini, Formaggi, Mozzarella"),
                    onUncheck = {},
                    onCheckout = {},
                    colors = togoColors(),
                    typography = togoTypography(),
                    spacing = togoSpacing(),
                    tokens = componentTokens(),
                )
            }
        }

        val expandedDescription = "Presi, 1 voce. Doppio tocco per collassare."
        composeTestRule
            .onNodeWithContentDescription(expandedDescription)
            .assertExists()
            .assertHasClickAction()
            .assert(
                SemanticsMatcher.expectValue(
                    SemanticsProperties.StateDescription,
                    "espansa",
                )
            )
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))

        composeTestRule.onNodeWithText("Presi (1)").assertExists()

        composeTestRule.onNodeWithContentDescription(expandedDescription).performClick()

        composeTestRule
            .onNodeWithContentDescription("Presi, 1 voce. Doppio tocco per espandere.")
            .assertExists()
            .assert(
                SemanticsMatcher.expectValue(
                    SemanticsProperties.StateDescription,
                    "collassata",
                )
            )
    }

    @Test
    fun `fatte header announces expanded and collapsed states and toggles rows`() {
        val checkedAction = ActionItem(
            text = "Telefonare al medico",
            scope = ActionScope.SALUTE,
            isChecked = true,
        )
        composeTestRule.setContent {
            TogoTheme(darkTheme = false) {
                FatteSection(
                    items = listOf(checkedAction),
                    onUncheck = {},
                    onConclude = {},
                    colors = togoColors(),
                    typography = togoTypography(),
                    spacing = togoSpacing(),
                    tokens = componentTokens(),
                )
            }
        }

        val expandedHeader = "Fatte, 1 azione. Doppio tocco per collassare."
        composeTestRule.onNodeWithContentDescription(expandedHeader)
            .assertExists()
            .assertHasClickAction()
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
            .assert(
                SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "espansa")
            )
        composeTestRule.onNodeWithText("Telefonare al medico").assertExists()

        composeTestRule.onNodeWithContentDescription(expandedHeader).performClick()
        val collapsedHeader = "Fatte, 1 azione. Doppio tocco per espandere."
        composeTestRule.onNodeWithContentDescription(collapsedHeader)
            .assertHasClickAction()
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
            .assert(
                SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "collassata")
            )
        composeTestRule.onNodeWithText("Telefonare al medico").assertDoesNotExist()

        composeTestRule.onNodeWithContentDescription(collapsedHeader).performClick()
        composeTestRule.onNodeWithText("Telefonare al medico").assertExists()
    }

    @Test
    fun `voice fab exposes labels for every state`() {
        // Un solo setContent: lo stato viene aggiornato tra le asserzioni.
        var state by mutableStateOf<VoiceRecognitionState>(VoiceRecognitionState.Idle)
        var processingInvoked = false

        composeTestRule.setContent {
            TogoTheme(darkTheme = false) {
                VoiceFab(state = state, onClick = { processingInvoked = true })
            }
        }

        // Idle
        composeTestRule
            .onNodeWithContentDescription("Aggiungi prodotto con la voce. Pulsante.")
            .assertExists()

        // Listening
        composeTestRule.runOnIdle { state = VoiceRecognitionState.Listening }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Ascolto...").assertExists()
        composeTestRule
            .onNodeWithContentDescription("Interrompi ascolto")
            .assertExists()

        // Processing: etichetta + descrizione e nessuna attivazione
        composeTestRule.runOnIdle { state = VoiceRecognitionState.Processing }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Elaborazione in corso...").assertExists()
        val processingDescription = "Elaborazione in corso. Attendere."
        composeTestRule
            .onNodeWithContentDescription(processingDescription)
            .assertExists()
            .assertIsNotEnabled()
            .performClick()
        assertFalse(
            "durante l'elaborazione il FAB non deve avviare un nuovo ascolto",
            processingInvoked
        )

        // Error: comunica l'azione di riprova/nuovo prodotto
        composeTestRule.runOnIdle {
            state = VoiceRecognitionState.Error(ErrorCode.UNKNOWN, "boom")
        }
        composeTestRule.waitForIdle()
        composeTestRule
            .onNodeWithText("Errore di riconoscimento. Tocca per riprovare.")
            .assertExists()
        composeTestRule.onNodeWithContentDescription("Riprova").assertExists()

        // Result: label visibile completa, descrizione FAB limitata all'azione
        composeTestRule.runOnIdle { state = VoiceRecognitionState.Result("Pane") }
        composeTestRule.waitForIdle()
        composeTestRule
            .onNodeWithText("Prodotto riconosciuto. Tocca per aggiungere un altro prodotto.")
            .assertExists()
        composeTestRule
            .onNodeWithContentDescription("Aggiungi un altro prodotto")
            .assertExists()
    }

    @Test
    fun `voice bar button exposes accessible state labels and disables processing`() {
        var state by mutableStateOf<VoiceRecognitionState>(VoiceRecognitionState.Idle)
        var invokedWhileProcessing = false

        composeTestRule.setContent {
            TogoTheme(darkTheme = false) {
                VoiceBarButton(state = state, onClick = {
                    if (state is VoiceRecognitionState.Processing) invokedWhileProcessing = true
                })
            }
        }

        composeTestRule
            .onNodeWithContentDescription("Aggiungi prodotto con la voce. Pulsante.")
            .assertExists()

        composeTestRule.runOnIdle { state = VoiceRecognitionState.Listening }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithContentDescription("Interrompi ascolto").assertExists()

        composeTestRule.runOnIdle { state = VoiceRecognitionState.Processing }
        composeTestRule.waitForIdle()
        composeTestRule
            .onNodeWithContentDescription("Elaborazione in corso. Attendere.")
            .assertExists()
            .assertIsNotEnabled()
            .performClick()
        assertFalse("durante processing il pulsante vocale non deve attivarsi", invokedWhileProcessing)

        composeTestRule.runOnIdle { state = VoiceRecognitionState.Error(ErrorCode.UNKNOWN, "err") }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithContentDescription("Riprova").assertExists()

        composeTestRule.runOnIdle { state = VoiceRecognitionState.Result("Pane") }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithContentDescription("Aggiungi un altro prodotto").assertExists()
    }

    @Test
    fun `app settings intent points to package details`() {
        val intent = appSettingsIntent("it.togo.app")

        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, intent.action)
        assertEquals("package:it.togo.app", intent.data.toString())
    }

    @Test
    fun `voice fab starts and cancels listening with granted permission`() {
        val gateway = FakeVoiceGateway()
        val voiceAssistantViewModel = createAssistantViewModel(gateway)
        val viewModel = ActiveListViewModel(
            shoppingRepository = FakeShoppingListRepository(),
            catalogRepository = FakeCatalogRepository(),
        )
        shadowOf(RuntimeEnvironment.getApplication())
            .grantPermissions(Manifest.permission.RECORD_AUDIO)

        composeTestRule.setContent {
            TogoTheme(darkTheme = false) {
                ActiveListScreen(
                    viewModel = viewModel,
                    voiceAssistantViewModel = voiceAssistantViewModel,
                    voiceGateway = AndroidVoiceRecognitionGateway(),
                    onEvent = {},
                )
            }
        }

        composeTestRule
            .onNodeWithContentDescription("Aggiungi prodotto con la voce. Pulsante.")
            .performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            gateway.state.value is VoiceRecognitionState.Listening
        }
        composeTestRule.waitForIdle()
        composeTestRule
            .onNodeWithContentDescription("Chiudi assistente")
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            gateway.state.value is VoiceRecognitionState.Idle
        }
    }

    @Test
    fun `voice fab does not start listening when permission is denied`() {
        val gateway = FakeVoiceGateway()
        val voiceAssistantViewModel = createAssistantViewModel(gateway)
        val viewModel = ActiveListViewModel(
            shoppingRepository = FakeShoppingListRepository(),
            catalogRepository = FakeCatalogRepository(),
        )
        shadowOf(RuntimeEnvironment.getApplication())
            .denyPermissions(Manifest.permission.RECORD_AUDIO)

        composeTestRule.setContent {
            TogoTheme(darkTheme = false) {
                ActiveListScreen(
                    viewModel = viewModel,
                    voiceAssistantViewModel = voiceAssistantViewModel,
                    voiceGateway = AndroidVoiceRecognitionGateway(),
                    onEvent = {},
                )
            }
        }

        composeTestRule
            .onNodeWithContentDescription("Aggiungi prodotto con la voce. Pulsante.")
            .performClick()
        composeTestRule.waitForIdle()

        assertTrue(
            "senza permesso il gateway non deve iniziare l'ascolto",
            gateway.state.value is VoiceRecognitionState.Idle,
        )
    }

    @Test
    fun `settings opens learned rules and back returns to active list`() {
        composeTestRule.setContent {
            TogoTheme(darkTheme = false) {
                AppNavigator(
                    onActiveListEvent = {},
                    activeListContent = { onEvent ->
                        androidx.compose.foundation.layout.Column {
                            Text("Lista attiva")
                            Button(onClick = { onEvent(UiEvent.NavigateToSettings) }) {
                                Text("Impostazioni")
                            }
                        }
                    },
                    settingsContent = { onOpenLearnedRules, _, onBack ->
                        androidx.compose.foundation.layout.Column {
                            Text("Menù impostazioni")
                            Button(onClick = onOpenLearnedRules) { Text("Regole apprese") }
                            Button(onClick = onBack) { Text("Indietro") }
                        }
                    },
                    learnedRulesContent = { onBack ->
                        androidx.compose.foundation.layout.Column {
                            Text("Regole apprese")
                            Button(onClick = onBack) { Text("Indietro") }
                        }
                    },
                    historyContent = { onBack ->
                        androidx.compose.foundation.layout.Column {
                            Text("Storico")
                            Button(onClick = onBack) { Text("Indietro") }
                        }
                    },
                )
            }
        }

        composeTestRule.onNodeWithText("Lista attiva").assertExists()
        composeTestRule.onNodeWithText("Impostazioni").performClick()
        composeTestRule.onNodeWithText("Menù impostazioni").assertExists()
        composeTestRule.onNodeWithText("Regole apprese").performClick()
        composeTestRule.onNodeWithText("Regole apprese").assertExists()
        composeTestRule.onNodeWithText("Indietro").performClick()
        composeTestRule.onNodeWithText("Menù impostazioni").assertExists()
        composeTestRule.onNodeWithText("Indietro").performClick()
        composeTestRule.onNodeWithText("Lista attiva").assertExists()
    }

    @Test
    fun `real settings button opens learned rules`() {
        val viewModel = ActiveListViewModel(
            shoppingRepository = FakeShoppingListRepository(),
            catalogRepository = FakeCatalogRepository(),
        )
        val voiceAssistantViewModel = createAssistantViewModel()

        composeTestRule.setContent {
            TogoTheme(darkTheme = false) {
                AppNavigator(
                    onActiveListEvent = viewModel::onEvent,
                    activeListContent = { onEvent ->
                        ActiveListScreen(
                            viewModel = viewModel,
                            voiceAssistantViewModel = voiceAssistantViewModel,
                            voiceGateway = AndroidVoiceRecognitionGateway(),
                            onEvent = onEvent,
                        )
                    },
                    settingsContent = { onOpenLearnedRules, onOpenAbout, onBack ->
                        SettingsScreen(
                            onOpenLearnedRules = onOpenLearnedRules,
                            onOpenAbout = onOpenAbout,
                            onBack = onBack,
                        )
                    },
                    learnedRulesContent = { onBack ->
                        androidx.compose.foundation.layout.Column {
                            Text("Regole apprese")
                            Button(onClick = onBack) { Text("Indietro") }
                        }
                    },
                    historyContent = { onBack ->
                        androidx.compose.foundation.layout.Column {
                            Text("Storico")
                            Button(onClick = onBack) { Text("Indietro") }
                        }
                    },
                )
            }
        }

        composeTestRule.onNodeWithContentDescription("Impostazioni").performClick()
        composeTestRule.onNodeWithText("Regole apprese").assertExists()
        composeTestRule.onNodeWithText("Informazioni su TOGO").assertExists()
        composeTestRule.onNodeWithText("Regole apprese").performClick()
        composeTestRule.onNodeWithText("Regole apprese").assertExists()
        composeTestRule.onNodeWithText("Indietro").performClick()
        composeTestRule.onNodeWithText("Regole apprese").assertExists()
        composeTestRule.onNodeWithContentDescription("Indietro").performClick()
        composeTestRule
            .onNodeWithContentDescription("Aggiungi voce")
            .assertExists()
    }

    @Test
    fun `voice gateway launcher follows composition lifecycle`() {
        val viewModel = ActiveListViewModel(
            shoppingRepository = FakeShoppingListRepository(),
            catalogRepository = FakeCatalogRepository(),
        )
        val voiceAssistantViewModel = createAssistantViewModel()
        val gateway = AndroidVoiceRecognitionGateway()
        var showScreen by mutableStateOf(true)

        composeTestRule.setContent {
            TogoTheme(darkTheme = false) {
                if (showScreen) {
                    ActiveListScreen(
                        viewModel = viewModel,
                        voiceAssistantViewModel = voiceAssistantViewModel,
                        voiceGateway = gateway,
                        onEvent = {},
                    )
                }
            }
        }

        composeTestRule.waitForIdle()
        assertTrue("il launcher deve essere registrato mentre la schermata è visibile", gateway.isLauncherRegistered)

        composeTestRule.runOnIdle { showScreen = false }
        composeTestRule.waitForIdle()
        assertFalse("il launcher deve essere rilasciato all'uscita della schermata", gateway.isLauncherRegistered)
    }

    @Test
    fun `all checked items keep presi section visible`() {
        val viewModel = ActiveListViewModel(
            shoppingRepository = FakeShoppingListRepository(items = listOf(checkedItem)),
            catalogRepository = FakeCatalogRepository(),
        )
        val voiceAssistantViewModel = createAssistantViewModel()

        composeTestRule.setContent {
            TogoTheme(darkTheme = false) {
                ActiveListScreen(
                    viewModel = viewModel,
                    voiceAssistantViewModel = voiceAssistantViewModel,
                    voiceGateway = AndroidVoiceRecognitionGateway(),
                    onEvent = viewModel::onEvent,
                )
            }
        }

        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule.onAllNodesWithText("Concludi spesa").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule
            .onNodeWithContentDescription("Presi, 1 voce. Doppio tocco per collassare.")
            .assertExists()
        composeTestRule.onNodeWithText("Concludi spesa").assertExists()
        composeTestRule.onNode(
            hasTestTag("presi_section") and hasAnyDescendant(hasText("Concludi spesa"))
        ).assertExists()

        composeTestRule.onNodeWithText("Concludi spesa").performClick()
        // Le voci in "Presi" sono quelle da concludere (spec 2-5): il checkout
        // non deve lamentare "nessuna voce attiva".
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule.onAllNodesWithText("Spesa conclusa (1 voce)")
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        // Regressione 22/10: una sola snackbar, nessun testo duplicato.
        composeTestRule
            .onAllNodesWithText("Spesa conclusa (1 voce)")
            .assertCountEquals(1)
    }

    @Test
    fun `production active list advances through Tab order and skips collapsed items`() {
        val viewModel = ActiveListViewModel(
            shoppingRepository = FakeShoppingListRepository(items = listOf(checkedItem)),
            catalogRepository = FakeCatalogRepository(),
        )
        val voiceAssistantViewModel = createAssistantViewModel()

        composeTestRule.setContent {
            TogoTheme(darkTheme = false) {
                ActiveListScreen(
                    viewModel = viewModel,
                    voiceAssistantViewModel = voiceAssistantViewModel,
                    voiceGateway = AndroidVoiceRecognitionGateway(),
                    onEvent = viewModel::onEvent,
                )
            }
        }

        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule.onAllNodesWithText("Concludi spesa").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule
            .onNodeWithContentDescription("Presi, 1 voce. Doppio tocco per collassare.")
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Concludi spesa").assertDoesNotExist()
        composeTestRule.onNodeWithContentDescription("Latte").assertDoesNotExist()

        val history = composeTestRule.onNodeWithContentDescription("Storico")
        history.performSemanticsAction(SemanticsActions.RequestFocus)
        history.assertIsFocused()
        history.performKeyInput { pressKey(Key.Tab) }
        composeTestRule.onNodeWithContentDescription("Torna a Spesa").assertIsFocused()
        history.assertIsNotFocused()
        composeTestRule.onNodeWithContentDescription("Torna a Spesa")
            .performKeyInput { pressKey(Key.Tab) }
        composeTestRule.onNodeWithContentDescription("Vai a Da fare").assertIsFocused()
        composeTestRule.onNodeWithContentDescription("Vai a Da fare")
            .performKeyInput { pressKey(Key.DirectionRight) }
        composeTestRule.onNodeWithContentDescription("Vai a Da fare").assertIsNotFocused()
    }

    @Test
    fun `single flow shows each item only once`() {
        val taxonomy = listOf(
            TaxonomyLevel.Level1(id = 1L, name = "Latticini", sortOrder = 1),
            TaxonomyLevel.Level2(id = 2L, name = "Formaggi", sortOrder = 1, level1Id = 1L),
            TaxonomyLevel.Level3(id = 3L, name = "Mozzarella", sortOrder = 1, level2Id = 2L),
        )
        val viewModel = ActiveListViewModel(
            shoppingRepository = FakeShoppingListRepository(items = listOf(uncheckedItem)),
            catalogRepository = FakeCatalogRepository(
                taxonomy = taxonomy,
                products = mapOf(
                    1L to CanonicalProduct(id = 1L, name = "Mozzarella", level3Id = 3L),
                ),
            ),
        )
        val voiceAssistantViewModel = createAssistantViewModel()

        composeTestRule.setContent {
            TogoTheme(darkTheme = false) {
                ActiveListScreen(
                    viewModel = viewModel,
                    voiceAssistantViewModel = voiceAssistantViewModel,
                    voiceGateway = AndroidVoiceRecognitionGateway(),
                    onEvent = {},
                )
            }
        }

        val description = "Mozzarella, 2 pezzi, Latticini, Formaggi, Mozzarella, " +
            "non selezionato. Doppio tocco per modificare."
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule.onAllNodesWithContentDescription(description)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeTestRule.onAllNodesWithContentDescription(description).assertCountEquals(1)
    }

    @Test
    fun `presi checkout button invokes callback`() {
        var checkoutInvoked = false

        composeTestRule.setContent {
            TogoTheme(darkTheme = false) {
                PresiSection(
                    items = listOf(checkedItem),
                    productNames = mapOf(1L to "Mozzarella"),
                    categoryLabels = mapOf(1L to "Latticini, Formaggi, Mozzarella"),
                    onUncheck = {},
                    onCheckout = { checkoutInvoked = true },
                    colors = togoColors(),
                    typography = togoTypography(),
                    spacing = togoSpacing(),
                    tokens = componentTokens(),
                )
            }
        }

        composeTestRule.onNodeWithText("Concludi spesa").assertExists().performClick()
        assertTrue("il pulsante deve invocare il checkout", checkoutInvoked)
    }

    @Test
    fun `active list app bar exposes meaningful descriptions`() {
        val viewModel = ActiveListViewModel(
            shoppingRepository = FakeShoppingListRepository(),
            catalogRepository = FakeCatalogRepository(),
        )
        val voiceAssistantViewModel = createAssistantViewModel()

        composeTestRule.setContent {
            TogoTheme(darkTheme = false) {
                ActiveListScreen(
                    viewModel = viewModel,
                    voiceAssistantViewModel = voiceAssistantViewModel,
                    voiceGateway = AndroidVoiceRecognitionGateway(),
                    onEvent = {},
                )
            }
        }

        composeTestRule.onNodeWithContentDescription("Storico").assertExists()
        composeTestRule.onNodeWithContentDescription("Condividi lista").assertExists()
        composeTestRule.onNodeWithContentDescription("Impostazioni").assertExists()
        composeTestRule.onNodeWithContentDescription("Aggiungi voce").assertExists()
        composeTestRule
            .onNodeWithContentDescription("Aggiungi prodotto con la voce. Pulsante.")
            .assertExists()

        assertEmptyShareOnBothPages(viewModel)
    }

    @Test
    fun `condivisione con sole voci spuntate mostra feedback senza dialog da entrambe le pagine`() {
        val viewModel = setShareScreen(
            items = listOf(checkedItem),
            actions = listOf(ActionItem(text = "Già fatta", scope = ActionScope.CASA, isChecked = true)),
        )
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            viewModel.uiState.value.checkedItems.size == 1 && viewModel.uiState.value.checkedActions.size == 1
        }
        assertEmptyShareOnBothPages(viewModel)
    }

    private fun assertEmptyShareOnBothPages(viewModel: ActiveListViewModel) {
        val application = shadowOf(RuntimeEnvironment.getApplication())
        for (page in ActiveListPage.pagerPages) {
            composeTestRule.runOnIdle {
                viewModel.onEvent(UiEvent.SelectPage(page))
                // Ogni pagina deve produrre il proprio feedback, senza riusare quello precedente.
                ShadowToast.reset()
            }
            composeTestRule.onNodeWithContentDescription("Condividi lista").assertIsEnabled().performClick()
            composeTestRule.onNodeWithTag("share_dialog_confirm").assertDoesNotExist()
            composeTestRule.onNodeWithText("Solo spesa (0)").assertDoesNotExist()
            composeTestRule.onNodeWithText("Solo azioni (0)").assertDoesNotExist()
            composeTestRule.onNodeWithText("Entrambe (0)").assertDoesNotExist()
            composeTestRule.runOnIdle {
                assertEquals("Non c'è nulla da condividere", ShadowToast.getTextOfLatestToast())
                assertEquals(null, application.peekNextStartedActivity())
            }
        }
    }

    @Test
    fun `feedback condivisione vuota resta immediato con snackbar checkout e tap ripetuti`() {
        val viewModel = setShareScreen(items = listOf(checkedItem), actions = emptyList())
        composeTestRule.waitUntil(timeoutMillis = 5_000) { viewModel.uiState.value.checkedItems.size == 1 }
        composeTestRule.runOnIdle { viewModel.onEvent(UiEvent.Checkout) }
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule.onAllNodesWithText("Spesa conclusa (1 voce)")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText("Spesa conclusa (1 voce)").assertExists()
        repeat(2) {
            composeTestRule.runOnIdle { ShadowToast.reset() }
            composeTestRule.onNodeWithContentDescription("Condividi lista").performClick()
            composeTestRule.runOnIdle {
                assertEquals("Non c'è nulla da condividere", ShadowToast.getTextOfLatestToast())
                assertEquals(null, shadowOf(RuntimeEnvironment.getApplication()).peekNextStartedActivity())
            }
            composeTestRule.onNodeWithTag("share_dialog_confirm").assertDoesNotExist()
            // Il feedback non elimina la possibilità di annullare il checkout.
            composeTestRule.onNodeWithText("Spesa conclusa (1 voce)").assertExists()
            composeTestRule.onNodeWithText("Rimetti in lista").assertExists()
        }
    }

    @Test
    fun `condivisione con sola spesa consente solo prodotti da entrambe le pagine`() {
        assertSinglePartShareFromBothPages(shoppingAvailable = true)
    }

    @Test
    fun `condivisione con sole azioni consente solo azioni da entrambe le pagine`() {
        assertSinglePartShareFromBothPages(shoppingAvailable = false)
    }

    private fun assertSinglePartShareFromBothPages(shoppingAvailable: Boolean) {
        val items = if (shoppingAvailable) listOf(uncheckedItem, checkedItem) else listOf(checkedItem)
        val checkedAction = ActionItem(text = "Già fatta", scope = ActionScope.CASA, isChecked = true)
        val actions = if (shoppingAvailable) listOf(checkedAction) else listOf(
            ActionItem(text = "Chiamare papà", scope = ActionScope.CASA), checkedAction,
        )
        val viewModel = setShareScreen(items, actions)
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            viewModel.uiState.value.activeCount == (if (shoppingAvailable) 1 else 0) &&
                viewModel.uiState.value.activeActionsCount == (if (shoppingAvailable) 0 else 1)
        }
        val availableLabel = if (shoppingAvailable) "Solo spesa (1)" else "Solo azioni (1)"
        val unavailableLabel = if (shoppingAvailable) "Solo azioni (0)" else "Solo spesa (0)"
        val expectedText = if (shoppingAvailable) {
            "[LATTICINI]\n+ FORMAGGI\n- MOZZARELLA\n  Mozzarella 2 pz"
        } else {
            "[DA FARE]\n+ CASA\n- A TEMPO PERSO\n  Chiamare papà"
        }
        val expectedSubject = if (shoppingAvailable) "Lista spesa TOGO" else "Cose da fare TOGO"
        val application = shadowOf(RuntimeEnvironment.getApplication())
        for (page in ActiveListPage.pagerPages) {
            composeTestRule.runOnIdle { viewModel.onEvent(UiEvent.SelectPage(page)) }
            composeTestRule.onNodeWithContentDescription("Condividi lista").performClick()
            val defaultAvailable = (page == ActiveListPage.SHOPPING) == shoppingAvailable
            composeTestRule.onNodeWithText(if (defaultAvailable) availableLabel else unavailableLabel)
                .assertIsSelected()
            if (defaultAvailable) {
                composeTestRule.onNodeWithTag("share_dialog_confirm").assertIsEnabled()
            } else {
                composeTestRule.onNodeWithTag("share_dialog_confirm").assertIsNotEnabled()
            }
            composeTestRule.onNodeWithText(unavailableLabel).assertIsNotEnabled()
                .assert(hasText("Nessuna voce"))
            composeTestRule.onNodeWithText("Entrambe (1)").assertIsNotEnabled()
                .assert(hasText("Nessuna voce"))
            composeTestRule.onNodeWithText(availableLabel).assertIsEnabled().performClick()
            composeTestRule.onNodeWithTag("share_dialog_confirm").assertIsEnabled().performClick()
            composeTestRule.onNodeWithTag("share_dialog_confirm").assertDoesNotExist()
            composeTestRule.waitUntil(timeoutMillis = 5_000) {
                application.peekNextStartedActivity() != null
            }
            val chooser = requireNotNull(application.nextStartedActivity)
            assertEquals(Intent.ACTION_CHOOSER, chooser.action)
            val payload = requireNotNull(chooser.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java))
            assertEquals(Intent.ACTION_SEND, payload.action)
            assertEquals("text/plain", payload.type)
            assertEquals(expectedText, payload.getStringExtra(Intent.EXTRA_TEXT))
            assertEquals(expectedSubject, payload.getStringExtra(Intent.EXTRA_SUBJECT))
        }
    }

    private fun setShareScreen(items: List<ShoppingItem>, actions: List<ActionItem>): ActiveListViewModel {
        val viewModel = ActiveListViewModel(
            shoppingRepository = FakeShoppingListRepository(items, actions),
            catalogRepository = FakeCatalogRepository(
                taxonomy = listOf(
                    TaxonomyLevel.Level1(id = 1L, name = "Latticini", sortOrder = 1),
                    TaxonomyLevel.Level2(id = 2L, name = "Formaggi", sortOrder = 1, level1Id = 1L),
                    TaxonomyLevel.Level3(id = 3L, name = "Mozzarella", sortOrder = 1, level2Id = 2L),
                ),
                products = mapOf(1L to CanonicalProduct(id = 1L, name = "Mozzarella", level3Id = 3L)),
            ),
        )
        val voiceAssistantViewModel = createAssistantViewModel()
        composeTestRule.setContent {
            TogoTheme(darkTheme = false) {
                ActiveListScreen(
                    viewModel = viewModel,
                    voiceAssistantViewModel = voiceAssistantViewModel,
                    voiceGateway = AndroidVoiceRecognitionGateway(),
                    onEvent = {},
                )
            }
        }
        return viewModel
    }

    @Test
    fun `conferma condivisione invia testo e oggetto corretti nello sharesheet per ogni scelta`() {
        val viewModel = ActiveListViewModel(
            shoppingRepository = FakeShoppingListRepository(
                items = listOf(uncheckedItem),
                actions = listOf(
                    ActionItem(text = "Chiamare papà", scope = ActionScope.CASA),
                    ActionItem(text = "Già fatta", scope = ActionScope.CASA, isChecked = true),
                ),
            ),
            catalogRepository = FakeCatalogRepository(
                taxonomy = listOf(
                    TaxonomyLevel.Level1(id = 1L, name = "Latticini", sortOrder = 1),
                    TaxonomyLevel.Level2(id = 2L, name = "Formaggi", sortOrder = 1, level1Id = 1L),
                    TaxonomyLevel.Level3(id = 3L, name = "Mozzarella", sortOrder = 1, level2Id = 2L),
                ),
                products = mapOf(1L to CanonicalProduct(id = 1L, name = "Mozzarella", level3Id = 3L)),
            ),
        )
        val voiceAssistantViewModel = createAssistantViewModel()
        composeTestRule.setContent {
            TogoTheme(darkTheme = false) {
                ActiveListScreen(
                    viewModel = viewModel,
                    voiceAssistantViewModel = voiceAssistantViewModel,
                    voiceGateway = AndroidVoiceRecognitionGateway(),
                    onEvent = {},
                )
            }
        }
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            viewModel.uiState.value.activeCount == 1 && viewModel.uiState.value.activeActionsCount == 1
        }

        val expectedActions = "[DA FARE]\n+ CASA\n- A TEMPO PERSO\n  Chiamare papà"
        val expectedShopping = "[LATTICINI]\n+ FORMAGGI\n- MOZZARELLA\n  Mozzarella 2 pz"
        val application = shadowOf(RuntimeEnvironment.getApplication())
        listOf(
            Triple("Solo spesa (1)", expectedShopping, "Lista spesa TOGO"),
            Triple("Solo azioni (1)", expectedActions, "Cose da fare TOGO"),
            Triple("Entrambe (2)", "$expectedShopping\n\n$expectedActions", "Lista spesa e cose da fare TOGO"),
        ).forEach { (choice, expectedText, expectedSubject) ->
            composeTestRule.onNodeWithContentDescription("Condividi lista").performClick()
            composeTestRule.onNodeWithText(choice).performClick()
            composeTestRule.onNodeWithTag("share_dialog_confirm").performClick()
            composeTestRule.waitUntil(timeoutMillis = 5_000) {
                application.peekNextStartedActivity() != null
            }
            val chooser = requireNotNull(application.nextStartedActivity)
            assertEquals(Intent.ACTION_CHOOSER, chooser.action)
            val payload = requireNotNull(chooser.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java))
            assertEquals(Intent.ACTION_SEND, payload.action)
            assertEquals("text/plain", payload.type)
            assertEquals(expectedText, payload.getStringExtra(Intent.EXTRA_TEXT))
            assertEquals(expectedSubject, payload.getStringExtra(Intent.EXTRA_SUBJECT))
        }
    }

    @Test
    fun `view model maps checked item to canonical category label`() {
        val taxonomy = listOf(
            TaxonomyLevel.Level1(id = 1L, name = "Latticini", sortOrder = 1),
            TaxonomyLevel.Level2(id = 2L, name = "Formaggi", sortOrder = 1, level1Id = 1L),
            TaxonomyLevel.Level3(id = 3L, name = "Mozzarella", sortOrder = 1, level2Id = 2L),
            TaxonomyLevel.Level1(id = 4L, name = "Dispensa", sortOrder = 2),
            TaxonomyLevel.Level2(id = 5L, name = "Panetteria", sortOrder = 1, level1Id = 4L),
            TaxonomyLevel.Level3(id = 6L, name = "Pane", sortOrder = 1, level2Id = 5L),
        )
        val activeItem = ShoppingItem(productId = 2L, quantity = 1.0, unit = StandardUnit.PIECE)
        val checked = ShoppingItem(productId = 1L, quantity = 2.0, unit = StandardUnit.PIECE, isChecked = true)

        val viewModel = ActiveListViewModel(
            shoppingRepository = FakeShoppingListRepository(items = listOf(activeItem, checked)),
            catalogRepository = FakeCatalogRepository(
                taxonomy = taxonomy,
                products = mapOf(
                    1L to CanonicalProduct(id = 1L, name = "Mozzarella", level3Id = 3L),
                    2L to CanonicalProduct(id = 2L, name = "Pane", level3Id = 6L),
                ),
            ),
        )
        val voiceAssistantViewModel = createAssistantViewModel()

        composeTestRule.setContent {
            TogoTheme(darkTheme = false) {
                ActiveListScreen(
                    viewModel = viewModel,
                    voiceAssistantViewModel = voiceAssistantViewModel,
                    voiceGateway = AndroidVoiceRecognitionGateway(),
                    onEvent = {},
                )
            }
        }

        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule
                .onAllNodesWithContentDescription(
                    "Mozzarella, 2 pezzi, Latticini, Formaggi, Mozzarella, selezionato."
                )
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

        composeTestRule
            .onNodeWithContentDescription(
                "Mozzarella, 2 pezzi, Latticini, Formaggi, Mozzarella, selezionato."
            )
            .assertExists()
    }

    @Test
    fun `quantityLabel formats large numbers without scientific notation`() {
        assertEquals("1000000 pezzi", quantityLabel(1000000.0, StandardUnit.PIECE))
        assertEquals("1000000,5 pezzi", quantityLabel(1000000.5, StandardUnit.PIECE))
        assertEquals("10000000000 pezzi", quantityLabel(1.0E10, StandardUnit.PIECE))
        assertEquals("0,125 grammi", quantityLabel(0.125, StandardUnit.GRAM))
        assertEquals("0 pezzi", quantityLabel(0.0, StandardUnit.PIECE))
    }

    @Test
    fun `quantityLabel uses Italian decimals and full unit names`() {
        assertEquals("2 pezzi", quantityLabel(2.0, StandardUnit.PIECE))
        assertEquals("1 pezzo", quantityLabel(1.0, StandardUnit.PIECE))
        assertEquals("1,5 litri", quantityLabel(1.5, StandardUnit.LITER))
        assertEquals("2,5 bottiglie", quantityLabel(2.5, StandardUnit.BOTTLE))
        assertEquals("1000 grammi", quantityLabel(1000.0, StandardUnit.GRAM))
        assertEquals("1 grammo", quantityLabel(1.0, StandardUnit.GRAM))
        assertEquals("3 lattine", quantityLabel(3.0, StandardUnit.CAN))
        assertEquals("1 pentola", quantityLabel(1.0, StandardUnit.POT))
        assertEquals("1 vasetto", quantityLabel(1.0, StandardUnit.JAR))
    }

    @Test
    fun `quantity text and talkback agree for large quantities`() {
        val item = uncheckedItem.copy(quantity = 1.0E10)
        composeTestRule.setContent {
            TogoTheme(darkTheme = false) {
                ItemRow(
                    item = item,
                    productName = "Pezzi",
                    categoryLabel = "Varie",
                    onCheckChange = {},
                    onClick = {},
                    onDelete = {},
                )
            }
        }

        composeTestRule.onNodeWithText("10000000000 pz").assertExists()
        composeTestRule
            .onNodeWithContentDescription(
                "Pezzi, 10000000000 pezzi, Varie, non selezionato. Doppio tocco per modificare."
            )
            .assertExists()
    }

    // --- Fakes di dominio per comporre la schermata senza DB ---

    private class FakeShoppingListRepository(
        private val items: List<ShoppingItem> = emptyList(),
        private val actions: List<ActionItem> = emptyList(),
    ) : ShoppingListRepository {
        override fun getActions(): Flow<List<ActionItem>> = flowOf(actions)
        override fun getAllItems(): Flow<List<ShoppingItem>> = flowOf(items)
        override fun getActiveItems(): Flow<List<ShoppingItem>> =
            flowOf(items.filter { !it.isChecked })
        override fun getCheckedItems(): Flow<List<ShoppingItem>> =
            flowOf(items.filter { it.isChecked })
        override suspend fun insert(item: ShoppingItem) = Unit
        override suspend fun update(item: ShoppingItem) = Unit
        override suspend fun delete(itemId: String) = Unit
        override suspend fun getByProductId(productId: Long): ShoppingItem? =
            items.firstOrNull { it.productId == productId }
        override suspend fun checkout(checkedItemIds: List<String>): Boolean = true
    }

    private class FakeCatalogRepository(
        private val taxonomy: List<TaxonomyLevel> = emptyList(),
        private val products: Map<Long, CanonicalProduct> = emptyMap()
    ) : CatalogRepository {
        override fun search(query: String): Flow<List<CanonicalProduct>> =
            flowOf(products.values.filter { it.name.contains(query, ignoreCase = true) })
        override suspend fun getById(id: Long): CanonicalProduct? = products[id]
        override fun getTaxonomy(): Flow<List<TaxonomyLevel>> = flowOf(taxonomy)
    }

    private fun createAssistantViewModel(
        gateway: ConversationalVoiceGateway = FakeVoiceGateway(),
    ): VoiceAssistantViewModel {
        val shoppingRepo = FakeShoppingListRepository()
        val catalogRepo = FakeCatalogRepository()
        val engine = VoiceDialogEngine(
            commandParser = VoiceCommandParser(),
            resolveVoiceProductUseCase = ResolveVoiceProductUseCase(catalogRepo),
            resolveDuplicateUseCase = ResolveShoppingItemDuplicateUseCase(shoppingRepo),
        )
        return VoiceAssistantViewModel(
            dialogEngine = engine,
            ttsGateway = FakeTtsGateway(),
            voiceGateway = gateway,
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
