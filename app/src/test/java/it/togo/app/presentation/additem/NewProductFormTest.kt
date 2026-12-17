package it.togo.app.presentation.additem

import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import it.togo.app.domain.model.CanonicalProduct
import it.togo.app.domain.model.CategorySuggestion
import it.togo.app.domain.model.SuggestionConfidence
import it.togo.app.domain.model.SuggestionReason
import it.togo.app.domain.model.TaxonomyLevel
import it.togo.app.ui.theme.TogoTheme
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Test Compose (Robolectric) del form "Nuovo prodotto" (Story 7.1).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NewProductFormTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val taxonomy = listOf(
        TaxonomyLevel.Level1(id = 1L, name = "Alimentari", sortOrder = 1),
        TaxonomyLevel.Level2(id = 21L, name = "Bevande", sortOrder = 1, level1Id = 1L),
        TaxonomyLevel.Level3(
            id = 12L,
            name = "Bevande vegetali",
            sortOrder = 1,
            level2Id = 21L,
            isUserDefined = false,
        ),
    )

    @Before
    fun setup() {
        stopKoin()
    }

    private fun setForm(
        name: String = "",
        level1Id: Long? = null,
        level2Id: Long? = null,
        level3Id: Long? = null,
        error: String? = null,
        isSaving: Boolean = false,
        isLevel3ProposalVisible: Boolean = false,
        newLevel3Name: String = "",
        level3ProposalError: String? = null,
        isCreatingLevel3: Boolean = false,
        onShowLevel3Proposal: () -> Unit = {},
        onHideLevel3Proposal: () -> Unit = {},
        onNewLevel3NameChange: (String) -> Unit = {},
        onCreateLevel3: () -> Unit = {},
    ) {
        composeTestRule.setContent {
            TogoTheme(darkTheme = false) {
                NewProductForm(
                    name = name,
                    taxonomy = taxonomy,
                    level1Id = level1Id,
                    level2Id = level2Id,
                    level3Id = level3Id,
                    error = error,
                    isSaving = isSaving,
                    isLevel3ProposalVisible = isLevel3ProposalVisible,
                    newLevel3Name = newLevel3Name,
                    level3ProposalError = level3ProposalError,
                    isCreatingLevel3 = isCreatingLevel3,
                    onNameChange = {},
                    onLevel1Select = {},
                    onLevel2Select = {},
                    onLevel3Select = {},
                    onShowLevel3Proposal = onShowLevel3Proposal,
                    onHideLevel3Proposal = onHideLevel3Proposal,
                    onNewLevel3NameChange = onNewLevel3NameChange,
                    onCreateLevel3 = onCreateLevel3,
                    onCancel = {},
                    onCreate = {},
                )
            }
        }
    }

    @Test
    fun `stato incompleto disabilita Crea prodotto`() {
        setForm(name = "Latte di avena", level1Id = 1L, level2Id = 21L)

        composeTestRule.onNodeWithText("Crea prodotto").assertIsNotEnabled()
    }

    @Test
    fun `nome vuoto disabilita Crea prodotto anche con tassonomia completa`() {
        setForm(name = "", level1Id = 1L, level2Id = 21L, level3Id = 12L)

        composeTestRule.onNodeWithText("Crea prodotto").assertIsNotEnabled()
    }

    @Test
    fun `stato completo abilita Crea prodotto`() {
        setForm(name = "Latte di avena", level1Id = 1L, level2Id = 21L, level3Id = 12L)

        composeTestRule.onNodeWithText("Crea prodotto").assertIsEnabled()
    }

    @Test
    fun `stato di salvataggio mostra Creazione e disabilita le azioni`() {
        setForm(
            name = "Latte di avena",
            level1Id = 1L,
            level2Id = 21L,
            level3Id = 12L,
            isSaving = true,
        )

        composeTestRule.onNodeWithText("Creazione...").assertExists().assertIsNotEnabled()
        composeTestRule.onNodeWithText("Annulla").assertIsNotEnabled()
    }

    @Test
    fun `errore valorizzato e visibile`() {
        setForm(error = "Seleziona Livello 1, Livello 2 e Livello 3")

        composeTestRule.onNodeWithText("Seleziona Livello 1, Livello 2 e Livello 3").assertExists()
    }

    @Test
    fun `Proponi nuovo Livello 3 non visibile senza Livello 2`() {
        setForm(level1Id = 1L)

        composeTestRule.onNodeWithText("Proponi nuovo Livello 3").assertDoesNotExist()
    }

    @Test
    fun `Proponi nuovo Livello 3 visibile con Livello 2 selezionato`() {
        setForm(level1Id = 1L, level2Id = 21L)

        composeTestRule.onNodeWithText("Proponi nuovo Livello 3").assertExists()
    }

    @Test
    fun `click su Proponi nuovo Livello 3 invoca il callback`() {
        var clicks = 0
        setForm(
            level1Id = 1L,
            level2Id = 21L,
            onShowLevel3Proposal = { clicks++ },
        )

        composeTestRule.onNodeWithText("Proponi nuovo Livello 3").performClick()

        assertEquals(1, clicks)
    }

    @Test
    fun `pannello aperto con nome vuoto disabilita Crea Livello 3`() {
        setForm(
            level1Id = 1L,
            level2Id = 21L,
            isLevel3ProposalVisible = true,
        )

        composeTestRule.onNodeWithText("Nome nuovo Livello 3 *").assertExists()
        composeTestRule.onNodeWithText("Crea Livello 3").assertIsNotEnabled()
    }

    @Test
    fun `pannello con nome abilita Crea Livello 3 e invoca il callback`() {
        var clicks = 0
        setForm(
            level1Id = 1L,
            level2Id = 21L,
            isLevel3ProposalVisible = true,
            newLevel3Name = "Bevande bio",
            onCreateLevel3 = { clicks++ },
        )

        composeTestRule.onNodeWithText("Crea Livello 3")
            .assertIsEnabled()
            .performClick()

        assertEquals(1, clicks)
    }

    @Test
    fun `errore della proposta Livello 3 visibile`() {
        setForm(
            level1Id = 1L,
            level2Id = 21L,
            isLevel3ProposalVisible = true,
            level3ProposalError = "Inserisci il nome del nuovo Livello 3",
        )

        composeTestRule
            .onNodeWithText("Inserisci il nome del nuovo Livello 3")
            .assertExists()
    }

    @Test
    fun `non esistono azioni per creare Livello 1 o Livello 2`() {
        setForm(level1Id = 1L, level2Id = 21L)

        composeTestRule.onNodeWithText("Proponi nuovo Livello 1").assertDoesNotExist()
        composeTestRule.onNodeWithText("Proponi nuovo Livello 2").assertDoesNotExist()
    }

    @Test
    fun `creazione Livello 3 in corso mostra Creazione e disabilita i controlli`() {
        setForm(
            level1Id = 1L,
            level2Id = 21L,
            isLevel3ProposalVisible = true,
            newLevel3Name = "Bevande bio",
            isCreatingLevel3 = true,
        )

        composeTestRule.onNodeWithText("Creazione...").assertExists().assertIsNotEnabled()
        composeTestRule.onNodeWithText("Crea prodotto").assertIsNotEnabled()
        composeTestRule.onNodeWithText("Bevande bio").assertIsNotEnabled()
    }

    @Test
    fun `salvataggio prodotto disabilita Crea Livello 3`() {
        setForm(
            level1Id = 1L,
            level2Id = 21L,
            isLevel3ProposalVisible = true,
            newLevel3Name = "Bevande bio",
            isSaving = true,
        )

        composeTestRule.onNodeWithText("Crea Livello 3").assertIsNotEnabled()
    }

    @Test
    fun `Annulla proposta chiude solo il pannello e invoca il callback`() {
        var hides = 0
        setForm(
            level1Id = 1L,
            level2Id = 21L,
            isLevel3ProposalVisible = true,
            newLevel3Name = "Bevande bio",
            onHideLevel3Proposal = { hides++ },
        )

        composeTestRule.onNodeWithText("Annulla proposta").performClick()

        assertEquals(1, hides)
    }

    // ---- Story 2 (CAP-2 / CAP-3): vista compatta, alternative, Simile a..., Classifica dopo ----

    private val richTaxonomy = listOf(
        TaxonomyLevel.Level1(id = 1L, name = "Ortofrutta", sortOrder = 1),
        TaxonomyLevel.Level2(id = 11L, name = "Ortaggi freschi", sortOrder = 1, level1Id = 1L),
        TaxonomyLevel.Level3(id = 111L, name = "Legumi freschi", sortOrder = 1, level2Id = 11L),
        TaxonomyLevel.Level1(id = 2L, name = "Surgelati", sortOrder = 2),
        TaxonomyLevel.Level2(id = 21L, name = "Frutta e verdura surgelate", sortOrder = 1, level1Id = 2L),
        TaxonomyLevel.Level3(id = 211L, name = "Verdure e legumi", sortOrder = 1, level2Id = 21L),
        TaxonomyLevel.Level1(id = 3L, name = "Dispensa", sortOrder = 3),
        TaxonomyLevel.Level2(id = 31L, name = "Conserve e piatti pronti", sortOrder = 1, level1Id = 3L),
        TaxonomyLevel.Level3(id = 311L, name = "Legumi in scatola e in vaso", sortOrder = 1, level2Id = 31L),
        TaxonomyLevel.Level1(id = 4L, name = "Altri acquisti", sortOrder = 22),
        TaxonomyLevel.Level2(id = 41L, name = "Beni da classificare", sortOrder = 1, level1Id = 4L),
        TaxonomyLevel.Level3(id = 454L, name = "Alimentari da classificare", sortOrder = 1, level2Id = 41L),
        TaxonomyLevel.Level3(id = 455L, name = "Non alimentari da classificare", sortOrder = 2, level2Id = 41L),
    )

    private val suggestionLegumiFreschi = it.togo.app.domain.model.CategorySuggestion(
        level1Id = 1L,
        level1Name = "Ortofrutta",
        level2Id = 11L,
        level2Name = "Ortaggi freschi",
        level3Id = 111L,
        level3Name = "Legumi freschi",
        confidence = it.togo.app.domain.model.SuggestionConfidence.HIGH,
        score = 0.90,
        reason = it.togo.app.domain.model.SuggestionReason.SEMANTIC_LEXICON,
        exampleProducts = listOf("Fave fresche", "Piselli freschi"),
    )

    private val suggestionSurgelati = it.togo.app.domain.model.CategorySuggestion(
        level1Id = 2L,
        level1Name = "Surgelati",
        level2Id = 21L,
        level2Name = "Frutta e verdura surgelate",
        level3Id = 211L,
        level3Name = "Verdure e legumi",
        confidence = it.togo.app.domain.model.SuggestionConfidence.MEDIUM,
        score = 0.65,
        reason = it.togo.app.domain.model.SuggestionReason.CONTEXT_MODIFIER,
        exampleProducts = listOf("Piselli surgelati"),
    )

    private val suggestionScatola = it.togo.app.domain.model.CategorySuggestion(
        level1Id = 3L,
        level1Name = "Dispensa",
        level2Id = 31L,
        level2Name = "Conserve e piatti pronti",
        level3Id = 311L,
        level3Name = "Legumi in scatola e in vaso",
        confidence = it.togo.app.domain.model.SuggestionConfidence.MEDIUM,
        score = 0.55,
        reason = it.togo.app.domain.model.SuggestionReason.CATALOG_PRODUCT_MATCH,
        exampleProducts = listOf("Ceci in scatola"),
    )

    private val suggestionQuarta = it.togo.app.domain.model.CategorySuggestion(
        level1Id = 4L,
        level1Name = "Altri acquisti",
        level2Id = 41L,
        level2Name = "Beni da classificare",
        level3Id = 454L,
        level3Name = "Alimentari da classificare",
        confidence = it.togo.app.domain.model.SuggestionConfidence.LOW,
        score = 0.30,
        reason = it.togo.app.domain.model.SuggestionReason.TAXONOMY_NAME_MATCH,
        exampleProducts = emptyList(),
    )

    @Test
    fun `vista compatta HIGH mostra card percorso esempi max 2 chip collassa dropdown e abilita Crea prodotto`() {
        composeTestRule.setContent {
            TogoTheme(darkTheme = false) {
                NewProductForm(
                    name = "fagiolini",
                    taxonomy = richTaxonomy,
                    level1Id = 1L,
                    level2Id = 11L,
                    level3Id = 111L,
                    error = null,
                    isSaving = false,
                    isLevel3ProposalVisible = false,
                    newLevel3Name = "",
                    level3ProposalError = null,
                    isCreatingLevel3 = false,
                    onNameChange = {},
                    onLevel1Select = {},
                    onLevel2Select = {},
                    onLevel3Select = {},
                    onShowLevel3Proposal = {},
                    onHideLevel3Proposal = {},
                    onNewLevel3NameChange = {},
                    onCreateLevel3 = {},
                    onCancel = {},
                    onCreate = {},
                    categorySuggestions = listOf(
                        suggestionLegumiFreschi,
                        suggestionSurgelati,
                        suggestionScatola,
                        suggestionQuarta,
                    ),
                    topSuggestionConfidence = it.togo.app.domain.model.SuggestionConfidence.HIGH,
                    suggestedCategoryExamples = listOf("Fave fresche", "Piselli freschi"),
                    isCategoryEditorExpanded = false,
                    onSimilarProductQueryChange = {},
                    onParkUnclassifiedSelect = {},
                )
            }
        }

        composeTestRule.onNodeWithText("Ortofrutta › Ortaggi freschi › Legumi freschi").assertExists()
        composeTestRule.onNodeWithText("Esempi: Fave fresche, Piselli freschi").assertExists()
        composeTestRule.onNodeWithText("Surgelati › Verdure e legumi").assertExists()
        composeTestRule.onNodeWithText("Dispensa › Legumi in scatola e in vaso").assertExists()
        // Massimo 2 chip alternative
        composeTestRule.onNodeWithText("Altri acquisti › Alimentari da classificare").assertDoesNotExist()
        // Dropdown collassati, Modifica categoria presente, Crea prodotto subito abilitato
        composeTestRule.onNodeWithText("Livello 1 *").assertDoesNotExist()
        composeTestRule.onNodeWithText("Modifica categoria").assertExists()
        composeTestRule.onNodeWithText("Verifica la proposta").assertDoesNotExist()
        composeTestRule.onNodeWithText("Crea prodotto").assertIsEnabled()
    }

    @Test
    fun `vista compatta MEDIUM mostra nota discreta Verifica la proposta`() {
        composeTestRule.setContent {
            TogoTheme(darkTheme = false) {
                NewProductForm(
                    name = "fagiolini in scatola",
                    taxonomy = richTaxonomy,
                    level1Id = 3L,
                    level2Id = 31L,
                    level3Id = 311L,
                    error = null,
                    isSaving = false,
                    isLevel3ProposalVisible = false,
                    newLevel3Name = "",
                    level3ProposalError = null,
                    isCreatingLevel3 = false,
                    onNameChange = {},
                    onLevel1Select = {},
                    onLevel2Select = {},
                    onLevel3Select = {},
                    onShowLevel3Proposal = {},
                    onHideLevel3Proposal = {},
                    onNewLevel3NameChange = {},
                    onCreateLevel3 = {},
                    onCancel = {},
                    onCreate = {},
                    categorySuggestions = listOf(suggestionScatola, suggestionLegumiFreschi),
                    topSuggestionConfidence = it.togo.app.domain.model.SuggestionConfidence.MEDIUM,
                    suggestedCategoryExamples = listOf("Ceci in scatola"),
                    isCategoryEditorExpanded = false,
                    onSimilarProductQueryChange = {},
                    onParkUnclassifiedSelect = {},
                )
            }
        }

        composeTestRule.onNodeWithText("Verifica la proposta").assertExists()
        composeTestRule.onNodeWithText("Dispensa › Conserve e piatti pronti › Legumi in scatola e in vaso").assertExists()
        composeTestRule.onNodeWithText("Crea prodotto").assertIsEnabled()
    }

    @Test
    fun `confidenza LOW mostra Simile a Classifica dopo dropdown espansi e Crea prodotto disabilitato`() {
        composeTestRule.setContent {
            TogoTheme(darkTheme = false) {
                NewProductForm(
                    name = "xzqwert123",
                    taxonomy = richTaxonomy,
                    level1Id = null,
                    level2Id = null,
                    level3Id = null,
                    error = null,
                    isSaving = false,
                    isLevel3ProposalVisible = false,
                    newLevel3Name = "",
                    level3ProposalError = null,
                    isCreatingLevel3 = false,
                    onNameChange = {},
                    onLevel1Select = {},
                    onLevel2Select = {},
                    onLevel3Select = {},
                    onShowLevel3Proposal = {},
                    onHideLevel3Proposal = {},
                    onNewLevel3NameChange = {},
                    onCreateLevel3 = {},
                    onCancel = {},
                    onCreate = {},
                    topSuggestionConfidence = it.togo.app.domain.model.SuggestionConfidence.LOW,
                    isCategoryEditorExpanded = true,
                    onSimilarProductQueryChange = {},
                    onParkUnclassifiedSelect = {},
                )
            }
        }

        composeTestRule.onNodeWithText("Simile a…").assertExists()
        composeTestRule.onNodeWithText("Classifica dopo").assertExists()
        composeTestRule.onNodeWithText("Alimentare").assertExists()
        composeTestRule.onNodeWithText("Non alimentare").assertExists()
        composeTestRule.onNodeWithText("Livello 1 *").assertExists()
        composeTestRule.onNodeWithText("Livello 2 *").assertExists()
        composeTestRule.onNodeWithText("Livello 3 *").assertExists()
        composeTestRule.onNodeWithText("Crea prodotto").assertIsNotEnabled()
    }

    @Test
    fun `tap su chip alternativa Modifica categoria Classifica dopo e Simile a invocano i callback`() {
        var chipSelected: it.togo.app.domain.model.CategorySuggestion? = null
        var editorToggled = 0
        var parkedFood: Boolean? = null
        var similarSelected: it.togo.app.domain.model.CanonicalProduct? = null
        val piselli = it.togo.app.domain.model.CanonicalProduct(
            id = 10L,
            name = "Piselli freschi",
            level3Id = 111L,
            level1Id = 1L,
            level1Name = "Ortofrutta",
            level2Id = 11L,
            level2Name = "Ortaggi freschi",
            level3Name = "Legumi freschi",
        )

        composeTestRule.setContent {
            TogoTheme(darkTheme = true) {
                NewProductForm(
                    name = "fagiolini",
                    taxonomy = richTaxonomy,
                    level1Id = 1L,
                    level2Id = 11L,
                    level3Id = 111L,
                    error = null,
                    isSaving = false,
                    isLevel3ProposalVisible = false,
                    newLevel3Name = "",
                    level3ProposalError = null,
                    isCreatingLevel3 = false,
                    onNameChange = {},
                    onLevel1Select = {},
                    onLevel2Select = {},
                    onLevel3Select = {},
                    onShowLevel3Proposal = {},
                    onHideLevel3Proposal = {},
                    onNewLevel3NameChange = {},
                    onCreateLevel3 = {},
                    onCancel = {},
                    onCreate = {},
                    categorySuggestions = listOf(suggestionLegumiFreschi, suggestionSurgelati),
                    topSuggestionConfidence = it.togo.app.domain.model.SuggestionConfidence.HIGH,
                    suggestedCategoryExamples = listOf("Fave fresche", "Piselli freschi"),
                    selectedCategorySourceLabel = "Da: Piselli freschi",
                    hasUserChosenCategory = true,
                    isCategoryEditorExpanded = false,
                    similarProductQuery = "piselli",
                    similarProductResults = listOf(piselli),
                    onAlternativeChipSelect = { chipSelected = it },
                    onToggleCategoryEditor = { editorToggled++ },
                    onSimilarProductQueryChange = {},
                    onSimilarProductSelect = { similarSelected = it },
                    onParkUnclassifiedSelect = { parkedFood = it },
                )
            }
        }

        // Badge "Da: Piselli freschi" visibile in dark mode
        composeTestRule.onNodeWithText("Da: Piselli freschi").assertExists()

        // Touch target >= 48dp e click su chip alternativa
        composeTestRule.onNodeWithText("Surgelati › Verdure e legumi")
            .performScrollTo()
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        assertEquals(suggestionSurgelati, chipSelected)

        // Click su risultato "Simile a…"
        composeTestRule.onNodeWithContentDescription(
            "Usa categoria di Piselli freschi: Ortofrutta › Ortaggi freschi › Legumi freschi"
        )
            .performScrollTo()
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        assertEquals(piselli, similarSelected)

        // Click su "Classifica dopo" -> Non alimentare
        composeTestRule.onNodeWithContentDescription("Classifica dopo come Non alimentare")
            .performScrollTo()
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        assertEquals(false, parkedFood)

        // Click su "Modifica categoria"
        composeTestRule.onNodeWithText("Modifica categoria")
            .performScrollTo()
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        assertEquals(1, editorToggled)
    }

    @Test
    fun `Modifica categoria espansa mostra dropdown precompilati e Proponi nuovo Livello 3`() {
        composeTestRule.setContent {
            TogoTheme(darkTheme = false) {
                NewProductForm(
                    name = "fagiolini",
                    taxonomy = richTaxonomy,
                    level1Id = 1L,
                    level2Id = 11L,
                    level3Id = 111L,
                    error = null,
                    isSaving = false,
                    isLevel3ProposalVisible = false,
                    newLevel3Name = "",
                    level3ProposalError = null,
                    isCreatingLevel3 = false,
                    onNameChange = {},
                    onLevel1Select = {},
                    onLevel2Select = {},
                    onLevel3Select = {},
                    onShowLevel3Proposal = {},
                    onHideLevel3Proposal = {},
                    onNewLevel3NameChange = {},
                    onCreateLevel3 = {},
                    onCancel = {},
                    onCreate = {},
                    categorySuggestions = listOf(suggestionLegumiFreschi),
                    topSuggestionConfidence = SuggestionConfidence.HIGH,
                    suggestedCategoryExamples = listOf("Fave fresche", "Piselli freschi"),
                    isCategoryEditorExpanded = true,
                    onSimilarProductQueryChange = {},
                    onParkUnclassifiedSelect = {},
                )
            }
        }

        composeTestRule.onNodeWithText("Ortofrutta").assertExists()
        composeTestRule.onNodeWithText("Ortaggi freschi").assertExists()
        composeTestRule.onNodeWithText("Legumi freschi").assertExists()
        composeTestRule.onNodeWithText("Proponi nuovo Livello 3").assertExists()
    }
}
