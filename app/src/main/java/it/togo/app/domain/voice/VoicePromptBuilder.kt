package it.togo.app.domain.voice

import it.togo.app.domain.model.CategorySuggestion
import it.togo.app.domain.model.CanonicalProduct
import it.togo.app.domain.model.ShoppingItem
import it.togo.app.domain.model.StandardUnit
import it.togo.app.domain.model.italianName
import it.togo.app.domain.model.quantityLabel
import it.togo.app.domain.usecase.DuplicateOutcomeAction

/**
 * Costruisce tutti i messaggi parlati dal TTS italiano durante la sessione vocale.
 */
class VoicePromptBuilder {

    fun categoryPrompt(
        name: String,
        suggestion: CategorySuggestion?,
        subsequent: Boolean = false,
        recalculated: Boolean = false,
        fromDisambiguation: Boolean = false,
        retry: Boolean = false,
    ): String {
        if (retry) return if (suggestion == null)
            "Non ho trovato una categoria per questo indizio. Dimmi un altro reparto o un prodotto simile, oppure dì da classificare o a mano."
        else "Non ho capito. Dì sì per confermare ${suggestion.level3Name}, altra, il reparto giusto, da classificare o a mano."
        if (suggestion == null) return if (subsequent)
            "Dimmi il reparto o un prodotto simile, oppure dì da classificare o a mano."
        else "Non ho $name in catalogo. Dimmi un prodotto simile o il reparto, oppure dì da classificare o a mano."
        val path = "${suggestion.level1Name}, ${suggestion.level3Name}"
        return when {
            recalculated -> "Ho trovato $path. Va bene?"
            subsequent -> "Allora in $path?"
            fromDisambiguation -> "Ok, creo $name. Lo aggiungo in $path?"
            else -> "Non ho $name in catalogo. Lo aggiungo in $path?"
        }
    }

    fun notFoundManualHandoffPrompt(spokenProduct: String): String {
        val label = spokenProduct.trim().ifBlank { "questo prodotto" }
        return "Non ho trovato $label in catalogo. Te lo apro per aggiungerlo a mano."
    }

    fun manualHandoffFromSelectionPrompt(spokenProduct: String): String {
        val label = spokenProduct.trim().ifBlank { "il prodotto" }
        return "Ok, apro la scheda per aggiungere $label a mano."
    }

    fun disambiguationPrompt(
        query: String,
        candidates: List<CanonicalProduct>,
        isRetry: Boolean = false,
    ): String {
        val spokenCandidates = candidates.take(MAX_SPOKEN_CANDIDATES)
        if (spokenCandidates.isEmpty()) {
            return "Non ho trovato prodotti adatti. Puoi aggiungerlo a mano o annullare."
        }
        val ordinals = listOf("uno", "due", "tre")
        val enumeration = spokenCandidates.mapIndexed { index, product ->
            "${ordinals[index]}, ${product.name}"
        }.joinToString("; ")

        return if (isRetry) {
            val maxOrdinal = ordinals[spokenCandidates.lastIndex]
            "Non ho capito la scelta. Dì da uno a $maxOrdinal, nuovo, oppure tocca il prodotto sullo schermo."
        } else {
            val prefix = if (candidates.size > MAX_SPOKEN_CANDIDATES) {
                "Ho trovato più prodotti per $query"
            } else {
                "Ho trovato ${candidates.size} prodotti per $query"
            }
            "$prefix: $enumeration. Quale scegli, oppure dì nuovo?"
        }
    }

    fun askQuantityPrompt(
        productName: String,
        isRetry: Boolean = false,
    ): String = if (isRetry) {
        "Dimmi la quantità per $productName, ad esempio due pezzi o cinquecento grammi, oppure dì salta."
    } else {
        "Quanta quantità di $productName? Puoi dire un numero o salta."
    }

    fun incompatibleUnitPrompt(
        spokenUnit: StandardUnit,
        compatibleUnits: List<StandardUnit>,
    ): String {
        val examples = compatibleUnits
            .take(3)
            .joinToString(" o ") { it.italianName(2.0) }
            .ifBlank { StandardUnit.PIECE.italianName(2.0) }
        return "${spokenUnit.italianName(2.0)} non è adatto per questo prodotto. Dimmi ad esempio in $examples, oppure salta."
    }

    fun askBrandPrompt(
        productName: String,
        isRetry: Boolean = false,
    ): String = if (isRetry) {
        "Dimmi la marca preferita per $productName, oppure dì salta."
    } else {
        "Di che marca? Puoi dirla o dire salta."
    }

    fun askVariantPrompt(
        isRetry: Boolean = false,
    ): String = if (isRetry) {
        "Dimmi una variante o gusto, oppure dì salta."
    } else {
        "C'è una variante particolare? Puoi dire salta."
    }

    fun askConditionPrompt(
        options: List<String>,
        isRetry: Boolean = false,
    ): String {
        val choices = options.joinToString(", ")
        return if (isRetry) {
            "Dimmi una opzione tra $choices, oppure dì salta."
        } else {
            "Come lo preferisci: $choices? Oppure dì salta."
        }
    }

    /**
     * Domanda diretta Opzione A in presenza di duplicato attivo in lista.
     */
    fun resolveDuplicatePrompt(
        productName: String,
        existingItem: ShoppingItem,
        draftQuantity: Double,
        draftUnit: StandardUnit,
        canSum: Boolean,
        isRetry: Boolean = false,
    ): String {
        val brandSuffix = existingItem.brand?.trim()?.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
        val location = if (existingItem.isChecked) "in Presi" else "in lista"
        val existingSummary = if (existingItem.hasQuantity) {
            "$productName$brandSuffix è già $location con ${quantityLabel(existingItem.quantity, existingItem.unit)}"
        } else {
            "$productName$brandSuffix è già $location"
        }

        if (isRetry) {
            return if (canSum) {
                "Non ho capito. Dì somma, sostituisci, a parte, oppure annulla."
            } else {
                "Non ho capito. Dì sostituisci, a parte, oppure annulla."
            }
        }

        return if (canSum) {
            val addedLabel = quantityLabel(draftQuantity, draftUnit)
            "$existingSummary. Vuoi sommare $addedLabel, sostituire, aggiungere a parte, o annullare?"
        } else {
            "$existingSummary. Vuoi sostituire, aggiungere a parte, o annullare?"
        }
    }

    fun incompatibleDuplicateSumPrompt(
        existingItem: ShoppingItem,
        draftUnit: StandardUnit,
    ): String {
        val existingUnitLabel = if (existingItem.hasQuantity) {
            existingItem.unit.italianName(existingItem.quantity)
        } else {
            "senza quantità"
        }
        return "Non posso sommare ${draftUnit.italianName(2.0)} con $existingUnitLabel. Vuoi sostituire, aggiungere a parte, o annullare?"
    }

    /**
     * Conferma esplicita finale per voci nuove:
     * `"Confermi di aggiungere <Prodotto>[, <qty unit>][, <marca>][, <variante>][, <conservazione>]?"`
     */
    fun confirmSummaryPrompt(
        product: CanonicalProduct,
        quantity: Double,
        unit: StandardUnit,
        brand: String?,
        variant: String?,
        condition: String?,
        isRetry: Boolean = false,
    ): String {
        val summary = buildSummaryPhrase(
            productName = product.name,
            quantity = quantity,
            unit = unit,
            brand = brand,
            variant = variant,
            condition = condition,
        )
        return if (isRetry) {
            "Non ho capito. Dì sì per confermare, o no per annullare: $summary?"
        } else {
            "Confermi di aggiungere $summary?"
        }
    }

    fun buildSummaryPhrase(
        productName: String,
        quantity: Double,
        unit: StandardUnit,
        brand: String?,
        variant: String?,
        condition: String?,
    ): String = buildList {
        add(productName)
        if (quantity.isFinite() && quantity > 0.0) {
            add(quantityLabel(quantity, unit))
        }
        brand?.trim()?.takeIf { it.isNotBlank() }?.let { add(it) }
        variant?.trim()?.takeIf { it.isNotBlank() }?.let { add(it) }
        condition?.trim()?.takeIf { it.isNotBlank() }?.let { add(it) }
    }.joinToString(", ")

    fun savedConfirmationPrompt(action: DuplicateOutcomeAction): String =
        when (action) {
            DuplicateOutcomeAction.SUMMED, DuplicateOutcomeAction.REPLACED -> "Aggiornato."
            DuplicateOutcomeAction.INSERTED, DuplicateOutcomeAction.SEPARATED -> "Aggiunto."
            DuplicateOutcomeAction.INCOMPATIBLE_SUM, DuplicateOutcomeAction.CANCELLED -> ""
        }

    fun retryPausedPrompt(): String =
        "Non riesco a sentirti bene. Usa i pulsanti sullo schermo o riprova."

    companion object {
        const val MAX_SPOKEN_CANDIDATES = 3
    }
}
