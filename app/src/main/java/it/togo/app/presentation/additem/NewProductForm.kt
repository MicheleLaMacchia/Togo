package it.togo.app.presentation.additem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import it.togo.app.domain.category.SemanticCategoryLexicon
import it.togo.app.domain.model.CanonicalProduct
import it.togo.app.domain.model.CategorySuggestion
import it.togo.app.domain.model.SuggestionConfidence
import it.togo.app.domain.model.TaxonomyLevel
import it.togo.app.ui.theme.togoColors
import it.togo.app.ui.theme.togoSpacing
import it.togo.app.ui.theme.togoTypography

/**
 * Form compatto per la creazione di un prodotto canonico user-defined
 * su una categoria esistente (Story 7.1 + Story 2 CAP-2/CAP-3).
 *
 * Vive dentro [AddItemBottomSheet] come sotto-flusso dello step 1.
 * Integra [CompactCategorySelector] per proposta automatica, esempi L3,
 * chip alternative, ricerca `"Simile a…"`, parcheggio `"Classifica dopo"` e
 * modifica manuale `L1/L2/L3` con eventuale proposta di nuovo Livello 3 (Story 7.2).
 */
@Composable
fun NewProductForm(
    name: String,
    taxonomy: List<TaxonomyLevel>,
    level1Id: Long?,
    level2Id: Long?,
    level3Id: Long?,
    error: String?,
    isSaving: Boolean,
    isLevel3ProposalVisible: Boolean,
    newLevel3Name: String,
    level3ProposalError: String?,
    isCreatingLevel3: Boolean,
    onNameChange: (String) -> Unit,
    onLevel1Select: (TaxonomyLevel.Level1) -> Unit,
    onLevel2Select: (TaxonomyLevel.Level2) -> Unit,
    onLevel3Select: (TaxonomyLevel.Level3) -> Unit,
    onShowLevel3Proposal: () -> Unit,
    onHideLevel3Proposal: () -> Unit,
    onNewLevel3NameChange: (String) -> Unit,
    onCreateLevel3: () -> Unit,
    onCancel: () -> Unit,
    onCreate: () -> Unit,
    categorySuggestions: List<CategorySuggestion> = emptyList(),
    topSuggestionConfidence: SuggestionConfidence = SuggestionConfidence.LOW,
    suggestedCategoryExamples: List<String> = emptyList(),
    selectedCategorySourceLabel: String? = null,
    hasUserChosenCategory: Boolean = false,
    isCategoryEditorExpanded: Boolean = true,
    similarProductQuery: String = "",
    similarProductResults: List<CanonicalProduct> = emptyList(),
    isSearchingSimilarProducts: Boolean = false,
    unclassifiedFoodSuggestion: CategorySuggestion? = null,
    unclassifiedNonFoodSuggestion: CategorySuggestion? = null,
    onAlternativeChipSelect: (CategorySuggestion) -> Unit = {},
    onToggleCategoryEditor: () -> Unit = {},
    onSimilarProductQueryChange: ((String) -> Unit)? = null,
    onSimilarProductSelect: (CanonicalProduct) -> Unit = {},
    onClearSimilarProductSearch: () -> Unit = {},
    onParkUnclassifiedSelect: ((Boolean) -> Unit)? = null,
) {
    val colors = togoColors()
    val typography = togoTypography()
    val spacing = togoSpacing()

    val busy = isSaving || isCreatingLevel3

    val canCreate = name.isNotBlank() &&
        level1Id != null &&
        level2Id != null &&
        level3Id != null &&
        !busy

    val canCreateLevel3 = newLevel3Name.isNotBlank() && !busy

    val foodFallback = taxonomy.filterIsInstance<TaxonomyLevel.Level3>()
        .firstOrNull {
            it.name.equals(SemanticCategoryLexicon.FOOD_UNCLASSIFIED_LEVEL3_NAME, ignoreCase = true)
        }
    val nonFoodFallback = taxonomy.filterIsInstance<TaxonomyLevel.Level3>()
        .firstOrNull {
            it.name.equals(SemanticCategoryLexicon.NON_FOOD_UNCLASSIFIED_LEVEL3_NAME, ignoreCase = true)
        }
    val canParkFood = unclassifiedFoodSuggestion != null || foodFallback != null
    val canParkNonFood = unclassifiedNonFoodSuggestion != null || nonFoodFallback != null

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(spacing.space3),
    ) {
        OutlinedTextField(
            value = name,
            onValueChange = onNameChange,
            label = { Text("Nome prodotto *", style = typography.caption) },
            singleLine = true,
            // L'errore può riguardare anche la selezione della categoria:
            // non marcare il nome come invalido se è già stato compilato.
            isError = error != null && name.isBlank(),
            enabled = !busy,
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = colors.accentHighlight,
                unfocusedBorderColor = colors.borderCrisp,
                focusedLabelColor = colors.accentHighlight,
                unfocusedLabelColor = colors.inkSecondary,
                focusedTextColor = colors.inkPrimary,
                unfocusedTextColor = colors.inkPrimary,
                errorBorderColor = colors.accentWarning,
                cursorColor = colors.accentHighlight,
            ),
            modifier = Modifier.fillMaxWidth(),
        )

        CompactCategorySelector(
            taxonomy = taxonomy,
            level1Id = level1Id,
            level2Id = level2Id,
            level3Id = level3Id,
            suggestions = categorySuggestions,
            topConfidence = topSuggestionConfidence,
            exampleProducts = suggestedCategoryExamples,
            sourceLabel = selectedCategorySourceLabel,
            hasUserChosenCategory = hasUserChosenCategory,
            isEditorExpanded = isCategoryEditorExpanded,
            enabled = !busy,
            similarProductQuery = similarProductQuery,
            similarProductResults = similarProductResults,
            isSearchingSimilarProducts = isSearchingSimilarProducts,
            showSimilarSearch = onSimilarProductQueryChange != null,
            showUnclassifiedActions = onParkUnclassifiedSelect != null && (canParkFood || canParkNonFood),
            canParkFood = canParkFood,
            canParkNonFood = canParkNonFood,
            foodUnclassifiedLevel3Id = unclassifiedFoodSuggestion?.level3Id ?: foodFallback?.id,
            nonFoodUnclassifiedLevel3Id = unclassifiedNonFoodSuggestion?.level3Id ?: nonFoodFallback?.id,
            onLevel1Select = onLevel1Select,
            onLevel2Select = onLevel2Select,
            onLevel3Select = onLevel3Select,
            onAlternativeChipSelect = onAlternativeChipSelect,
            onToggleEditor = onToggleCategoryEditor,
            onSimilarProductQueryChange = { query -> onSimilarProductQueryChange?.invoke(query) },
            onSimilarProductSelect = onSimilarProductSelect,
            onClearSimilarProductSearch = onClearSimilarProductSearch,
            onParkUnclassifiedSelect = { isFood -> onParkUnclassifiedSelect?.invoke(isFood) },
            editorExtraContent = if (level2Id != null) {
                {
                    // Story 7.2: proposta di un nuovo Livello 3, solo sotto un L2 esistente.
                    // Non esistono azioni per creare L1/L2.
                    if (!isLevel3ProposalVisible) {
                        TextButton(
                            onClick = onShowLevel3Proposal,
                            enabled = !busy,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = spacing.touchTargetMin),
                            colors = ButtonDefaults.textButtonColors(contentColor = colors.accentAction),
                        ) {
                            Text(
                                text = "Proponi nuovo Livello 3",
                                style = typography.itemMeta,
                                textAlign = TextAlign.Center,
                            )
                        }
                    } else {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(spacing.space2),
                        ) {
                            OutlinedTextField(
                                value = newLevel3Name,
                                onValueChange = onNewLevel3NameChange,
                                label = { Text("Nome nuovo Livello 3 *", style = typography.caption) },
                                singleLine = true,
                                enabled = !busy,
                                isError = level3ProposalError != null && newLevel3Name.isBlank(),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = colors.accentHighlight,
                                    unfocusedBorderColor = colors.borderCrisp,
                                    focusedLabelColor = colors.accentHighlight,
                                    unfocusedLabelColor = colors.inkSecondary,
                                    focusedTextColor = colors.inkPrimary,
                                    unfocusedTextColor = colors.inkPrimary,
                                    errorBorderColor = colors.accentWarning,
                                    cursorColor = colors.accentHighlight,
                                ),
                                modifier = Modifier.fillMaxWidth(),
                            )

                            if (level3ProposalError != null) {
                                Text(
                                    text = level3ProposalError,
                                    color = colors.warningInk,
                                    style = typography.caption,
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(spacing.space2),
                            ) {
                                OutlinedButton(
                                    onClick = onHideLevel3Proposal,
                                    enabled = !busy,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = spacing.touchTargetMin),
                                ) {
                                    Text("Annulla proposta", style = typography.sectionHeader)
                                }
                                Button(
                                    onClick = onCreateLevel3,
                                    enabled = canCreateLevel3,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = spacing.touchTargetMin),
                                ) {
                                    Text(
                                        text = if (isCreatingLevel3) "Creazione..." else "Crea Livello 3",
                                        style = typography.sectionHeader,
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                null
            },
        )

        if (error != null) {
            Text(
                text = error,
                color = colors.warningInk,
                style = typography.caption,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(spacing.space2),
        ) {
            OutlinedButton(
                onClick = onCancel,
                enabled = !busy,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = spacing.touchTargetMin),
            ) {
                Text("Annulla", style = typography.sectionHeader)
            }
            Button(
                onClick = onCreate,
                enabled = canCreate,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = spacing.touchTargetMin),
            ) {
                Text(
                    text = if (isSaving) "Creazione..." else "Crea prodotto",
                    style = typography.sectionHeader,
                )
            }
        }
    }
}
