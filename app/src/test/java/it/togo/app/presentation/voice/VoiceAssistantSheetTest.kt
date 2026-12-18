package it.togo.app.presentation.voice

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performScrollTo
import it.togo.app.domain.model.CanonicalProduct
import it.togo.app.domain.model.CategorySuggestion
import it.togo.app.domain.model.SuggestionConfidence
import it.togo.app.domain.model.SuggestionReason
import it.togo.app.domain.model.ResolutionOption
import it.togo.app.domain.model.ShoppingItem
import it.togo.app.domain.model.StandardUnit
import it.togo.app.domain.voice.VoiceDialogSnapshot
import it.togo.app.domain.voice.VoiceDialogStep
import it.togo.app.domain.voice.VoiceRecognitionState
import it.togo.app.ui.theme.TogoTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VoiceAssistantSheetTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Before
    fun setup() { stopKoin() }

    @After
    fun tearDown() { stopKoin() }

    @Test
    fun `categoria vocale mostra proposta alternative e azioni touch`() {
        val first = CategorySuggestion(
            1, "Ortofrutta", 2, "Ortaggi freschi", 3, "Legumi freschi",
            SuggestionConfidence.HIGH, 0.9, SuggestionReason.SEMANTIC_LEXICON, listOf("Piselli freschi"),
        )
        val alternative = first.copy(level1Id = 4, level1Name = "Surgelati", level3Id = 5, level3Name = "Verdure")
        var selected: CategorySuggestion? = null
        var parked: Boolean? = null
        var manual = false
        composeTestRule.setContent {
            TogoTheme(darkTheme = true) {
                VoiceAssistantSheet(
                    uiState = VoiceAssistantUiState(
                        isVisible = true,
                        snapshot = VoiceDialogSnapshot(
                            step = VoiceDialogStep.CategorizingNewProduct("Fagiolini", listOf(first, alternative)),
                        ),
                    ),
                    onToggleMute = {}, onCandidateSelected = {}, onQuickReply = {},
                    onSkipStep = {}, onFinishOrConfirm = {}, onDuplicateOptionSelected = {},
                    onRetryListening = {}, onOpenManualInput = { manual = true }, onCancel = {},
                    onCategorySelected = { selected = it }, onCategoryParked = { parked = it },
                )
            }
        }
        fun click(label: String) {
            composeTestRule.onNodeWithText(label).performScrollTo()
                .performSemanticsAction(SemanticsActions.OnClick)
        }
        click("Conferma categoria")
        assertEquals(first, selected)
        click("Surgelati › Verdure")
        assertEquals(alternative, selected)
        click("Non alimentare")
        assertEquals(false, parked)
        click("Inserisci a mano")
        assertTrue(manual)
    }

    @Test
    fun `disambiguazione mostra candidati e Nuovo prodotto e invoca callback al tap`() {
        val candidates = listOf(
            CanonicalProduct(1L, "Pizza Surgelata", 10L),
            CanonicalProduct(2L, "Base per pizza", 10L),
            CanonicalProduct(3L, "Preparato per pizza", 11L),
        )
        var selected: CanonicalProduct? = null
        var quickReply: String? = null

        composeTestRule.setContent {
            TogoTheme(darkTheme = false) {
                VoiceAssistantSheet(
                    uiState = VoiceAssistantUiState(
                        isVisible = true,
                        recognitionState = VoiceRecognitionState.Listening,
                        partialTranscript = "aggiungi la pizza",
                        promptText = "Ho trovato 3 prodotti per pizza: uno, Pizza Surgelata.",
                        snapshot = VoiceDialogSnapshot(
                            step = VoiceDialogStep.Disambiguating("pizza", candidates),
                        ),
                    ),
                    onToggleMute = {},
                    onCandidateSelected = { selected = it },
                    onQuickReply = { quickReply = it },
                    onSkipStep = {},
                    onFinishOrConfirm = {},
                    onDuplicateOptionSelected = {},
                    onRetryListening = {},
                    onOpenManualInput = {},
                    onCancel = {},
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("1. Pizza Surgelata")
            .assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        assertEquals(1L, selected?.id)

        composeTestRule.onNodeWithText("Nuovo prodotto")
            .assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        assertEquals("nuovo", quickReply)
    }

    @Test
    fun `conferma finale e duplicato opzione A mostrano i rispettivi controlli in dark theme`() {
        var dupOption: ResolutionOption? = null
        var mutedToggled = false

        val product = CanonicalProduct(1L, "Pizza Surgelata", 10L)
        val existing = ShoppingItem(id = "e1", productId = 1L, quantity = 1.0, unit = StandardUnit.PIECE)

        composeTestRule.setContent {
            TogoTheme(darkTheme = true) {
                VoiceAssistantSheet(
                    uiState = VoiceAssistantUiState(
                        isVisible = true,
                        promptText = "Pizza Surgelata è già in lista con 1 pezzo. Vuoi sommare 2 pezzi?",
                        snapshot = VoiceDialogSnapshot(
                            step = VoiceDialogStep.ResolvingDuplicate(existing, canSum = true),
                            selectedProduct = product,
                            quantity = 2.0,
                            unit = StandardUnit.PIECE,
                            hasQuantityBeenAddressed = true,
                            brand = "Buitoni",
                        ),
                    ),
                    onToggleMute = { mutedToggled = true },
                    onCandidateSelected = {},
                    onQuickReply = {},
                    onSkipStep = {},
                    onFinishOrConfirm = {},
                    onDuplicateOptionSelected = { dupOption = it },
                    onRetryListening = {},
                    onOpenManualInput = {},
                    onCancel = {},
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Prodotto: Pizza Surgelata").assertIsDisplayed()
        composeTestRule.onNodeWithText("Quantità: 2 pezzi").assertIsDisplayed()
        composeTestRule.onNodeWithText("Marca: Buitoni").assertIsDisplayed()

        composeTestRule.onNodeWithContentDescription("Muto")
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        assertTrue(mutedToggled)

        composeTestRule.onNodeWithText("Somma quantità")
            .assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        assertEquals(ResolutionOption.SUM, dupOption)
    }

    @Test
    fun `retryPaused mostra banner pausa e pulsante Riprova microfono`() {
        var retried = false
        var skipped = false

        composeTestRule.setContent {
            TogoTheme(darkTheme = false) {
                VoiceAssistantSheet(
                    uiState = VoiceAssistantUiState(
                        isVisible = true,
                        promptText = "Non riesco a sentirti bene.",
                        snapshot = VoiceDialogSnapshot(
                            step = VoiceDialogStep.RetryPaused(
                                pausedStep = VoiceDialogStep.AskingBrand,
                                reason = "Non riesco a sentirti bene.",
                            ),
                            selectedProduct = CanonicalProduct(1L, "Mele", 5L),
                        ),
                    ),
                    onToggleMute = {},
                    onCandidateSelected = {},
                    onQuickReply = {},
                    onSkipStep = { skipped = true },
                    onFinishOrConfirm = {},
                    onDuplicateOptionSelected = {},
                    onRetryListening = { retried = true },
                    onOpenManualInput = {},
                    onCancel = {},
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Riprova microfono")
            .assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        assertTrue(retried)

        composeTestRule.onNodeWithText("Salta")
            .assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        assertTrue(skipped)
    }

    @Test
    fun `permissionError mostra pulsante Apri Impostazioni solo quando isPermissionError e true`() {
        composeTestRule.setContent {
            TogoTheme(darkTheme = false) {
                VoiceAssistantSheet(
                    uiState = VoiceAssistantUiState(
                        isVisible = true,
                        promptText = "Permesso microfono mancante.",
                        snapshot = VoiceDialogSnapshot(
                            step = VoiceDialogStep.RetryPaused(
                                pausedStep = VoiceDialogStep.ListeningInitial,
                                reason = "Permesso microfono mancante.",
                                isPermissionError = true,
                            ),
                        ),
                    ),
                    onToggleMute = {},
                    onCandidateSelected = {},
                    onQuickReply = {},
                    onSkipStep = {},
                    onFinishOrConfirm = {},
                    onDuplicateOptionSelected = {},
                    onRetryListening = {},
                    onOpenManualInput = {},
                    onCancel = {},
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Riprova microfono").assertIsDisplayed()
        composeTestRule.onNodeWithText("Apri Impostazioni").assertIsDisplayed()
    }
}
