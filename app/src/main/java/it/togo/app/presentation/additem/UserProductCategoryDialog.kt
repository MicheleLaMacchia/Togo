package it.togo.app.presentation.additem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import it.togo.app.presentation.components.dialogAccessibilityModifier
import it.togo.app.ui.theme.togoColors
import it.togo.app.ui.theme.togoSpacing
import it.togo.app.ui.theme.togoTypography

@Composable
fun UserProductCategoryDialog(state: AddItemUiState, onEvent: (AddItemUiEvent) -> Unit) {
    val colors = togoColors()
    val spacing = togoSpacing()
    val typography = togoTypography()
    Dialog(
        onDismissRequest = { if (!state.isSavingCategoryRule) onEvent(AddItemUiEvent.HideCategoryCorrection) },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        androidx.compose.material3.Surface(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp)
                .then(dialogAccessibilityModifier("Cambia categoria")),
            color = colors.surfaceBase,
        ) {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()).padding(spacing.space4),
                verticalArrangement = Arrangement.spacedBy(spacing.space2),
            ) {
                Text("Cambia categoria", style = typography.itemTitle, color = colors.inkPrimary)
                CompactCategorySelector(
                    taxonomy = state.taxonomy,
                    level1Id = state.categoryCorrectionLevel1Id,
                    level2Id = state.categoryCorrectionLevel2Id,
                    level3Id = state.categoryCorrectionLevel3Id,
                    suggestions = state.categorySuggestions,
                    topConfidence = state.topSuggestionConfidence,
                    exampleProducts = state.suggestedCategoryExamples,
                    sourceLabel = state.selectedCategorySourceLabel,
                    hasUserChosenCategory = true,
                    isEditorExpanded = state.isNewProductCategoryExpanded,
                    enabled = !state.isSavingCategoryRule,
                    similarProductQuery = state.similarProductQuery,
                    similarProductResults = state.similarProductResults,
                    isSearchingSimilarProducts = state.isSearchingSimilarProducts,
                    canParkFood = state.unclassifiedFoodSuggestion != null,
                    canParkNonFood = state.unclassifiedNonFoodSuggestion != null,
                    foodUnclassifiedLevel3Id = state.unclassifiedFoodSuggestion?.level3Id,
                    nonFoodUnclassifiedLevel3Id = state.unclassifiedNonFoodSuggestion?.level3Id,
                    onLevel1Select = { onEvent(AddItemUiEvent.CategoryCorrectionLevel1Selected(it.id)) },
                    onLevel2Select = { onEvent(AddItemUiEvent.CategoryCorrectionLevel2Selected(it.id)) },
                    onLevel3Select = { onEvent(AddItemUiEvent.CategoryCorrectionLevel3Selected(it.id)) },
                    onAlternativeChipSelect = { onEvent(AddItemUiEvent.EditCategorySuggestionSelected(it)) },
                    onToggleEditor = { onEvent(AddItemUiEvent.ToggleEditCategoryEditor) },
                    onSimilarProductQueryChange = { onEvent(AddItemUiEvent.EditCategorySimilarQueryChanged(it)) },
                    onSimilarProductSelect = { onEvent(AddItemUiEvent.EditCategorySimilarSelected(it)) },
                    onClearSimilarProductSearch = { onEvent(AddItemUiEvent.EditCategorySimilarQueryChanged("")) },
                    onParkUnclassifiedSelect = { onEvent(AddItemUiEvent.EditCategoryParkSelected(it)) },
                )
                state.categoryCorrectionError?.let { Text(it, color = colors.warningInk) }
                Button(
                    onClick = { onEvent(AddItemUiEvent.ApplyCategoryCorrection) },
                    enabled = state.categoryCorrectionLevel3Id != null && !state.isSavingCategoryRule,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.accentAction, contentColor = colors.inkInverse,
                    ),
                ) { Text("Salva categoria") }
                TextButton(
                    onClick = { onEvent(AddItemUiEvent.HideCategoryCorrection) },
                    enabled = !state.isSavingCategoryRule,
                ) { Text("Annulla") }
            }
        }
    }
}
