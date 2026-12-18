package it.togo.app.presentation.additem

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import it.togo.app.domain.category.SemanticCategoryLexicon
import it.togo.app.domain.model.CanonicalProduct
import it.togo.app.domain.model.CategorySuggestion
import it.togo.app.domain.model.SuggestionConfidence
import it.togo.app.domain.model.TaxonomyLevel
import it.togo.app.ui.theme.togoColors
import it.togo.app.ui.theme.togoShapes
import it.togo.app.ui.theme.togoSpacing
import it.togo.app.ui.theme.togoTypography

/**
 * Selettore compatto e riusabile della categoria `L1 › L2 › L3` (CAP-2 / CAP-3).
 *
 * Mostra:
 * - card compatta con percorso `L1 › L2 › L3`, badge confidenza / origine (`"Da: <prodotto>"`), ed esempi dell'L3;
 * - fino a 2 chip alternative rapide (`"L1 › L3"`);
 * - campo di ricerca `"Simile a…"` (senza `LazyColumn` annidate, compatibile con `verticalScroll`);
 * - azioni rapide `"Classifica dopo"` (`Alimentare` / `Non alimentare`);
 * - sezione espandibile `"Modifica categoria"` con i 3 dropdown `L1/L2/L3` e uno slot opzionale [editorExtraContent].
 *
 * Progettato per il riuso tra [NewProductForm] (Story 2) e la modifica in-place (Story 5).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CompactCategorySelector(
    taxonomy: List<TaxonomyLevel>,
    level1Id: Long?,
    level2Id: Long?,
    level3Id: Long?,
    suggestions: List<CategorySuggestion> = emptyList(),
    topConfidence: SuggestionConfidence = SuggestionConfidence.LOW,
    exampleProducts: List<String> = emptyList(),
    sourceLabel: String? = null,
    hasUserChosenCategory: Boolean = false,
    isEditorExpanded: Boolean = true,
    enabled: Boolean = true,
    similarProductQuery: String = "",
    similarProductResults: List<CanonicalProduct> = emptyList(),
    isSearchingSimilarProducts: Boolean = false,
    showSimilarSearch: Boolean = true,
    showUnclassifiedActions: Boolean = true,
    canParkFood: Boolean = true,
    canParkNonFood: Boolean = true,
    foodUnclassifiedLevel3Id: Long? = null,
    nonFoodUnclassifiedLevel3Id: Long? = null,
    onLevel1Select: (TaxonomyLevel.Level1) -> Unit,
    onLevel2Select: (TaxonomyLevel.Level2) -> Unit,
    onLevel3Select: (TaxonomyLevel.Level3) -> Unit,
    onAlternativeChipSelect: (CategorySuggestion) -> Unit = {},
    onToggleEditor: () -> Unit = {},
    onSimilarProductQueryChange: (String) -> Unit = {},
    onSimilarProductSelect: (CanonicalProduct) -> Unit = {},
    onClearSimilarProductSearch: () -> Unit = {},
    onParkUnclassifiedSelect: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
    editorExtraContent: (@Composable () -> Unit)? = null,
) {
    val colors = togoColors()
    val typography = togoTypography()
    val spacing = togoSpacing()
    val shapes = togoShapes()

    val level1Options = remember(taxonomy) {
        taxonomy.filterIsInstance<TaxonomyLevel.Level1>()
    }
    val allLevel2 = remember(taxonomy) {
        taxonomy.filterIsInstance<TaxonomyLevel.Level2>()
    }
    val allLevel3 = remember(taxonomy) {
        taxonomy.filterIsInstance<TaxonomyLevel.Level3>()
    }

    val level2Options = remember(allLevel2, level1Id) {
        allLevel2.filter { it.level1Id == level1Id }
    }
    val level3Options = remember(allLevel3, level2Id) {
        allLevel3.filter { it.level2Id == level2Id }
    }

    val selectedL1 = level1Options.firstOrNull { it.id == level1Id }
    val selectedL2 = allLevel2.firstOrNull { it.id == level2Id }
    val selectedL3 = allLevel3.firstOrNull { it.id == level3Id }
    val matchingSuggestion = suggestions.firstOrNull { it.level3Id == level3Id }

    val selectedPathText = remember(selectedL1, selectedL2, selectedL3, matchingSuggestion) {
        when {
            selectedL1 != null && selectedL2 != null && selectedL3 != null ->
                "${selectedL1.name} › ${selectedL2.name} › ${selectedL3.name}"
            matchingSuggestion != null ->
                "${matchingSuggestion.level1Name} › ${matchingSuggestion.level2Name} › ${matchingSuggestion.level3Name}"
            selectedL3 != null ->
                listOfNotNull(selectedL1?.name, selectedL2?.name, selectedL3.name)
                    .joinToString(" › ")
                    .ifBlank { null }
            else -> null
        }
    }

    val displayedExamples = remember(exampleProducts, matchingSuggestion) {
        exampleProducts.ifEmpty { matchingSuggestion?.exampleProducts.orEmpty() }.take(3)
    }

    val alternativeSuggestions = remember(suggestions, level3Id, topConfidence) {
        if (topConfidence == SuggestionConfidence.LOW && level3Id == null) {
            emptyList()
        } else {
            suggestions.filter { it.level3Id != level3Id }.take(2)
        }
    }

    val isLowConfidenceUnselected = level3Id == null && topConfidence == SuggestionConfidence.LOW

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(spacing.space3),
    ) {
        // 1. Card compatta della categoria proposta o selezionata
        if (selectedPathText != null) {
            val isExplicitSource = !sourceLabel.isNullOrBlank()
            val showMediumVerify = !hasUserChosenCategory &&
                !isExplicitSource &&
                topConfidence == SuggestionConfidence.MEDIUM
            val showHighRecommended = !hasUserChosenCategory &&
                !isExplicitSource &&
                topConfidence == SuggestionConfidence.HIGH

            val headerLabel = if (hasUserChosenCategory || isExplicitSource) {
                "Categoria selezionata"
            } else {
                "Categoria proposta"
            }
            val badgeText = when {
                isExplicitSource -> sourceLabel
                showMediumVerify -> "Verifica la proposta"
                showHighRecommended -> "Consigliata"
                else -> null
            }

            val cardAccessibilityDescription = buildString {
                append("$headerLabel: $selectedPathText.")
                if (badgeText != null) append(" $badgeText.")
                if (displayedExamples.isNotEmpty()) {
                    append(" Esempi: ${displayedExamples.joinToString(", ")}.")
                }
            }

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics(mergeDescendants = true) {
                        contentDescription = cardAccessibilityDescription
                    },
                shape = shapes.md,
                color = colors.surfaceSubtle,
                border = BorderStroke(
                    width = 1.dp,
                    color = if (showMediumVerify) colors.accentWarning else colors.borderCrisp,
                ),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(spacing.space3),
                    verticalArrangement = Arrangement.spacedBy(spacing.space1),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = headerLabel,
                            style = typography.caption,
                            color = colors.inkSecondary,
                        )
                        if (badgeText != null) {
                            val badgeColors = when {
                                showMediumVerify -> Triple(
                                    colors.urgencyUrgentBg,
                                    colors.urgencyUrgentInk,
                                    colors.urgencyUrgentBorder,
                                )
                                isExplicitSource -> Triple(
                                    colors.urgencyExceptionalBg,
                                    colors.urgencyExceptionalInk,
                                    colors.urgencyExceptionalBorder,
                                )
                                else -> Triple(
                                    colors.surfaceCard,
                                    colors.successInk,
                                    colors.accentSuccess,
                                )
                            }
                            Surface(
                                shape = shapes.sm,
                                color = badgeColors.first,
                                contentColor = badgeColors.second,
                                border = BorderStroke(1.dp, badgeColors.third),
                            ) {
                                Text(
                                    text = badgeText,
                                    style = typography.badgeLabel,
                                    modifier = Modifier.padding(
                                        horizontal = spacing.space2,
                                        vertical = spacing.space1,
                                    ),
                                )
                            }
                        }
                    }

                    Text(
                        text = selectedPathText,
                        style = typography.sectionHeader,
                        color = colors.inkPrimary,
                    )

                    if (displayedExamples.isNotEmpty()) {
                        Text(
                            text = "Esempi: ${displayedExamples.joinToString(", ")}",
                            style = typography.caption,
                            color = colors.inkSecondary,
                        )
                    }
                }
            }
        }

        // 2. Fino a 2 chip di alternative rapide ("L1 › L3")
        if (alternativeSuggestions.isNotEmpty()) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(spacing.space1),
            ) {
                Text(
                    text = "Alternative rapide",
                    style = typography.caption,
                    color = colors.inkSecondary,
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(spacing.space2),
                    verticalArrangement = Arrangement.spacedBy(spacing.space2),
                ) {
                    alternativeSuggestions.forEach { suggestion ->
                        OutlinedButton(
                            onClick = { onAlternativeChipSelect(suggestion) },
                            enabled = enabled,
                            shape = shapes.md,
                            border = BorderStroke(1.dp, colors.borderCrisp),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = colors.surfaceCard,
                                contentColor = colors.inkPrimary,
                            ),
                            modifier = Modifier
                                .heightIn(min = spacing.touchTargetMin)
                                .semantics {
                                    contentDescription =
                                        "Seleziona alternativa ${suggestion.level1Name}, ${suggestion.level3Name}"
                                },
                        ) {
                            Text(
                                text = "${suggestion.level1Name} › ${suggestion.level3Name}",
                                style = typography.itemMeta,
                            )
                        }
                    }
                }
            }
        }

        // 3. Controlli rapidi: "Simile a…" e "Classifica dopo"
        // Con confidenza LOW (nessuna categoria ancora scelta) vengono evidenziati per primi.
        val hasUnclassifiedSection = showUnclassifiedActions && (canParkFood || canParkNonFood)
        val hasQuickAssist = showSimilarSearch || hasUnclassifiedSection
        if (hasQuickAssist) {
            val quickAssistContent: @Composable () -> Unit = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(spacing.space2),
                ) {
                    if (isLowConfidenceUnselected) {
                        Text(
                            text = when {
                                showSimilarSearch && hasUnclassifiedSection ->
                                    "Scegli da un prodotto simile, classifica dopo o usa i menu sotto"
                                showSimilarSearch ->
                                    "Scegli da un prodotto simile o usa i menu sotto"
                                else ->
                                    "Classifica dopo o usa i menu sotto"
                            },
                            style = typography.itemMeta,
                            color = colors.inkPrimary,
                        )
                    }

                    if (showSimilarSearch) {
                        OutlinedTextField(
                            value = similarProductQuery,
                            onValueChange = onSimilarProductQueryChange,
                            label = { Text("Simile a…", style = typography.caption) },
                            placeholder = {
                                Text(
                                    text = "Es. piselli, mozzarella, detersivo…",
                                    style = typography.itemMeta,
                                )
                            },
                            singleLine = true,
                            enabled = enabled,
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Filled.Search,
                                    contentDescription = null,
                                    tint = colors.inkMuted,
                                )
                            },
                            trailingIcon = {
                                when {
                                    isSearchingSimilarProducts -> {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            color = colors.accentHighlight,
                                            strokeWidth = 2.dp,
                                        )
                                    }
                                    similarProductQuery.isNotEmpty() -> {
                                        IconButton(
                                            onClick = onClearSimilarProductSearch,
                                            enabled = enabled,
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.Close,
                                                contentDescription = "Pulisci ricerca prodotto simile",
                                                tint = colors.inkSecondary,
                                            )
                                        }
                                    }
                                }
                            },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = colors.accentHighlight,
                                unfocusedBorderColor = colors.borderCrisp,
                                focusedLabelColor = colors.accentHighlight,
                                unfocusedLabelColor = colors.inkSecondary,
                                focusedTextColor = colors.inkPrimary,
                                unfocusedTextColor = colors.inkPrimary,
                                cursorColor = colors.accentHighlight,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = spacing.touchTargetMin),
                        )

                        val trimmedSimilarQuery = similarProductQuery.trim()
                        if (trimmedSimilarQuery.length >= 2) {
                            if (similarProductResults.isNotEmpty()) {
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = shapes.md,
                                    color = colors.surfaceCard,
                                    border = BorderStroke(1.dp, colors.borderCrisp),
                                ) {
                                    Column(modifier = Modifier.fillMaxWidth()) {
                                        val displayedResults = similarProductResults.take(8)
                                        displayedResults.forEachIndexed { index, product ->
                                            val productPath = resolveProductPath(
                                                product = product,
                                                level1Options = level1Options,
                                                allLevel2 = allLevel2,
                                                allLevel3 = allLevel3,
                                            )
                                            Column(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .heightIn(min = spacing.touchTargetMin)
                                                    .clickable(enabled = enabled) {
                                                        onSimilarProductSelect(product)
                                                    }
                                                    .semantics(mergeDescendants = true) {
                                                        contentDescription = if (productPath.isNotBlank()) {
                                                            "Usa categoria di ${product.name}: $productPath"
                                                        } else {
                                                            "Usa categoria di ${product.name}"
                                                        }
                                                    }
                                                    .padding(
                                                        horizontal = spacing.space3,
                                                        vertical = spacing.space2,
                                                    ),
                                                verticalArrangement = Arrangement.spacedBy(2.dp),
                                            ) {
                                                Text(
                                                    text = product.name,
                                                    style = typography.itemName,
                                                    color = colors.inkPrimary,
                                                )
                                                if (productPath.isNotBlank()) {
                                                    Text(
                                                        text = productPath,
                                                        style = typography.caption,
                                                        color = colors.inkSecondary,
                                                    )
                                                }
                                            }
                                            if (index < displayedResults.lastIndex) {
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .height(1.dp)
                                                        .background(colors.borderHairline),
                                                )
                                            }
                                        }
                                    }
                                }
                            } else if (!isSearchingSimilarProducts) {
                                Text(
                                    text = "Nessun prodotto simile trovato",
                                    style = typography.caption,
                                    color = colors.inkSecondary,
                                )
                            }
                        }
                    }

                    if (hasUnclassifiedSection) {
                        val isFoodSelected = level3Id != null && (
                            level3Id == foodUnclassifiedLevel3Id ||
                                selectedL3?.name.equals(
                                    SemanticCategoryLexicon.FOOD_UNCLASSIFIED_LEVEL3_NAME,
                                    ignoreCase = true,
                                )
                            )
                        val isNonFoodSelected = level3Id != null && (
                            level3Id == nonFoodUnclassifiedLevel3Id ||
                                selectedL3?.name.equals(
                                    SemanticCategoryLexicon.NON_FOOD_UNCLASSIFIED_LEVEL3_NAME,
                                    ignoreCase = true,
                                )
                            )

                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(spacing.space1),
                        ) {
                            Text(
                                text = "Classifica dopo",
                                style = typography.caption,
                                color = colors.inkSecondary,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(spacing.space2),
                            ) {
                                if (canParkFood) {
                                    OutlinedButton(
                                        onClick = { onParkUnclassifiedSelect(true) },
                                        enabled = enabled,
                                        shape = shapes.md,
                                        border = BorderStroke(
                                            width = if (isFoodSelected) 1.5.dp else 1.dp,
                                            color = if (isFoodSelected) colors.accentHighlight else colors.borderCrisp,
                                        ),
                                        colors = ButtonDefaults.outlinedButtonColors(
                                            containerColor = if (isFoodSelected) colors.surfaceSubtle else colors.surfaceCard,
                                            contentColor = colors.inkPrimary,
                                        ),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = spacing.touchTargetMin)
                                            .semantics {
                                                contentDescription = "Classifica dopo come Alimentare"
                                                if (isFoodSelected) stateDescription = "Selezionato"
                                            },
                                    ) {
                                        Text(
                                            text = "Alimentare",
                                            style = typography.itemMeta,
                                        )
                                    }
                                }
                                if (canParkNonFood) {
                                    OutlinedButton(
                                        onClick = { onParkUnclassifiedSelect(false) },
                                        enabled = enabled,
                                        shape = shapes.md,
                                        border = BorderStroke(
                                            width = if (isNonFoodSelected) 1.5.dp else 1.dp,
                                            color = if (isNonFoodSelected) colors.accentHighlight else colors.borderCrisp,
                                        ),
                                        colors = ButtonDefaults.outlinedButtonColors(
                                            containerColor = if (isNonFoodSelected) colors.surfaceSubtle else colors.surfaceCard,
                                            contentColor = colors.inkPrimary,
                                        ),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = spacing.touchTargetMin)
                                            .semantics {
                                                contentDescription = "Classifica dopo come Non alimentare"
                                                if (isNonFoodSelected) stateDescription = "Selezionato"
                                            },
                                    ) {
                                        Text(
                                            text = "Non alimentare",
                                            style = typography.itemMeta,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (isLowConfidenceUnselected) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = shapes.md,
                    color = colors.surfaceSubtle,
                    border = BorderStroke(1.5.dp, colors.accentHighlight),
                ) {
                    Box(modifier = Modifier.padding(spacing.space2)) {
                        quickAssistContent()
                    }
                }
            } else {
                quickAssistContent()
            }
        }

        // 4. Sezione espandibile "Modifica categoria" (3 dropdown L1/L2/L3 + slot opzionale L3)
        if (selectedPathText != null || suggestions.isNotEmpty()) {
            OutlinedButton(
                onClick = onToggleEditor,
                enabled = enabled,
                shape = shapes.md,
                border = BorderStroke(1.dp, colors.borderCrisp),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = colors.surfaceCard,
                    contentColor = colors.inkPrimary,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = spacing.touchTargetMin)
                    .semantics {
                        stateDescription = if (isEditorExpanded) "Espanso" else "Compresso"
                    },
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Modifica categoria",
                        style = typography.itemMeta,
                        color = colors.inkPrimary,
                    )
                    Icon(
                        imageVector = if (isEditorExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = null,
                        tint = colors.inkPrimary,
                    )
                }
            }
        }

        if (isEditorExpanded) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(spacing.space3),
            ) {
                TaxonomyDropdown(
                    label = "Livello 1 *",
                    placeholder = "Seleziona Livello 1",
                    selectedName = selectedL1?.name,
                    options = level1Options.map { it.id to it.name },
                    enabled = enabled,
                    onSelect = { id ->
                        level1Options.firstOrNull { it.id == id }?.let(onLevel1Select)
                    },
                )

                TaxonomyDropdown(
                    label = "Livello 2 *",
                    placeholder = "Seleziona Livello 2",
                    selectedName = selectedL2?.name,
                    options = level2Options.map { it.id to it.name },
                    enabled = enabled && level1Id != null,
                    onSelect = { id ->
                        level2Options.firstOrNull { it.id == id }?.let(onLevel2Select)
                    },
                )

                TaxonomyDropdown(
                    label = "Livello 3 *",
                    placeholder = "Seleziona Livello 3",
                    selectedName = selectedL3?.name,
                    options = level3Options.map { it.id to it.name },
                    enabled = enabled && level2Id != null,
                    onSelect = { id ->
                        level3Options.firstOrNull { it.id == id }?.let(onLevel3Select)
                    },
                )

                editorExtraContent?.invoke()
            }
        }
    }
}

private fun resolveProductPath(
    product: CanonicalProduct,
    level1Options: List<TaxonomyLevel.Level1>,
    allLevel2: List<TaxonomyLevel.Level2>,
    allLevel3: List<TaxonomyLevel.Level3>,
): String {
    val l3 = allLevel3.firstOrNull { it.id == product.level3Id }
    val l2 = l3?.let { node -> allLevel2.firstOrNull { it.id == node.level2Id } }
    val l1 = l2?.let { node -> level1Options.firstOrNull { it.id == node.level1Id } }
    val l1Name = product.level1Name ?: l1?.name
    val l2Name = product.level2Name ?: l2?.name
    val l3Name = product.level3Name ?: l3?.name
    return listOfNotNull(l1Name, l2Name, l3Name)
        .filter { it.isNotBlank() }
        .joinToString(" › ")
}

/**
 * Dropdown tassonomico basato sul pattern di `ProductCategorizationWizard`:
 * `ExposedDropdownMenuBox` + `OutlinedTextField(readOnly)`.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TaxonomyDropdown(
    label: String,
    placeholder: String,
    selectedName: String?,
    options: List<Pair<Long, String>>,
    enabled: Boolean,
    onSelect: (Long) -> Unit,
) {
    val typography = togoTypography()
    val spacing = togoSpacing()
    var expanded by remember { mutableStateOf(false) }

    ExposedDropdownMenuBox(
        expanded = expanded && enabled,
        onExpandedChange = { if (enabled) expanded = it },
        modifier = Modifier.fillMaxWidth(),
    ) {
        val colors = togoColors()
        OutlinedTextField(
            value = selectedName ?: "",
            onValueChange = {},
            readOnly = true,
            enabled = enabled,
            label = { Text(label, style = typography.caption) },
            placeholder = { Text(placeholder, style = typography.itemMeta) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded && enabled) },
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = colors.accentHighlight,
                unfocusedBorderColor = colors.borderCrisp,
                focusedLabelColor = colors.accentHighlight,
                unfocusedLabelColor = colors.inkSecondary,
                focusedTextColor = colors.inkPrimary,
                unfocusedTextColor = colors.inkPrimary,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = spacing.touchTargetMin)
                .menuAnchor(),
        )

        ExposedDropdownMenu(
            expanded = expanded && enabled,
            onDismissRequest = { expanded = false },
        ) {
            options.forEach { (id, name) ->
                DropdownMenuItem(
                    text = { Text(name, style = typography.itemMeta) },
                    onClick = {
                        onSelect(id)
                        expanded = false
                    },
                )
            }
        }
    }
}
