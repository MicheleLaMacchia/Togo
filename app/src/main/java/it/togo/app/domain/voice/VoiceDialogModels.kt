package it.togo.app.domain.voice

import it.togo.app.domain.model.CategorySuggestion
import it.togo.app.domain.model.CanonicalProduct
import it.togo.app.domain.model.ProductAttribute
import it.togo.app.domain.model.ResolutionOption
import it.togo.app.domain.model.ShoppingItem
import it.togo.app.domain.model.StandardUnit
import it.togo.app.domain.parser.ParsedCommand
import it.togo.app.domain.usecase.DuplicateOutcomeAction

/**
 * Stati della macchina a stati conversazionale dell'assistente vocale.
 */
sealed interface VoiceDialogStep {
    data object Idle : VoiceDialogStep
    data object ListeningInitial : VoiceDialogStep

    data class Disambiguating(
        val query: String,
        val candidates: List<CanonicalProduct>,
    ) : VoiceDialogStep

    data class CategorizingNewProduct(
        val productName: String,
        val suggestions: List<CategorySuggestion>,
        val currentIndex: Int = 0,
        val awaitingHint: Boolean = false,
    ) : VoiceDialogStep {
        val activeSuggestion: CategorySuggestion?
            get() = if (awaitingHint) null else suggestions.getOrNull(currentIndex)
    }

    data class AskingQuantity(
        val compatibleUnits: List<StandardUnit>,
    ) : VoiceDialogStep

    data object AskingBrand : VoiceDialogStep
    data object AskingVariant : VoiceDialogStep

    data class AskingCondition(
        val options: List<String>,
    ) : VoiceDialogStep

    data class ResolvingDuplicate(
        val existingItem: ShoppingItem,
        val canSum: Boolean,
    ) : VoiceDialogStep

    data object ConfirmingSummary : VoiceDialogStep

    data class RetryPaused(
        val pausedStep: VoiceDialogStep,
        val reason: String,
        val isPermissionError: Boolean = false,
    ) : VoiceDialogStep

    data class HandoffManualNewProduct(
        val prefillName: String,
        val prefillCommand: ParsedCommand,
        val suggestedLevel3Id: Long? = null,
    ) : VoiceDialogStep

    data class CompletedSaved(
        val item: ShoppingItem,
        val action: DuplicateOutcomeAction,
        val spokenConfirmation: String,
    ) : VoiceDialogStep

    data object Cancelled : VoiceDialogStep
}

/**
 * Snapshot immutabile dello stato conversazionale dopo ogni turno o interazione touch.
 */
data class VoiceDialogSnapshot(
    val step: VoiceDialogStep = VoiceDialogStep.Idle,
    val selectedProduct: CanonicalProduct? = null,
    val spokenQuery: String? = null,
    val initialCommand: ParsedCommand? = null,
    val quantity: Double = 0.0,
    val unit: StandardUnit = StandardUnit.PIECE,
    val compatibleUnits: List<StandardUnit> = listOf(StandardUnit.PIECE),
    val hasQuantityBeenAddressed: Boolean = false,
    val brand: String? = null,
    val hasBrandBeenAddressed: Boolean = false,
    val variant: String? = null,
    val hasVariantBeenAddressed: Boolean = false,
    val condition: String? = null,
    val hasConditionBeenAddressed: Boolean = false,
    val productAttributes: ProductAttribute? = null,
    val retryCountInCurrentStep: Int = 0,
    val maxRetriesPerStep: Int = DEFAULT_MAX_RETRIES_PER_STEP,
    val promptToSpeak: String? = null,
    val lastHeardText: String? = null,
    val shouldListenNext: Boolean = false,
) {
    val isTerminal: Boolean
        get() = step is VoiceDialogStep.HandoffManualNewProduct ||
            step is VoiceDialogStep.CompletedSaved ||
            step is VoiceDialogStep.Cancelled

    val canSkipCurrentStep: Boolean
        get() {
            val active = if (step is VoiceDialogStep.RetryPaused) step.pausedStep else step
            return active is VoiceDialogStep.AskingQuantity ||
                active is VoiceDialogStep.AskingBrand ||
                active is VoiceDialogStep.AskingVariant ||
                active is VoiceDialogStep.AskingCondition
        }

    companion object {
        const val DEFAULT_MAX_RETRIES_PER_STEP = 2
    }
}

/**
 * Azione globale trasversale riconosciuta dal parser di turno.
 */
enum class VoiceGlobalControl {
    CANCEL_SESSION,
    FINISH_EARLY,
    SKIP_FIELD,
    OPEN_MANUAL,
    REPEAT_PROMPT,
}

enum class AttributeFieldKind {
    BRAND,
    VARIANT,
    CONDITION,
}

sealed interface DisambiguationTurnResult {
    data class Selected(
        val product: CanonicalProduct,
        val trailingCommand: ParsedCommand? = null,
    ) : DisambiguationTurnResult

    data object NewProduct : DisambiguationTurnResult
    data object RepeatPrompt : DisambiguationTurnResult
    data object Cancel : DisambiguationTurnResult
    data object Unrecognized : DisambiguationTurnResult
}

sealed interface QuantityTurnResult {
    data class Parsed(
        val quantity: Double,
        val unit: StandardUnit,
        val bonusBrand: String? = null,
        val bonusCondition: String? = null,
    ) : QuantityTurnResult

    data class IncompatibleUnit(
        val quantity: Double,
        val spokenUnit: StandardUnit,
        val compatibleUnits: List<StandardUnit>,
    ) : QuantityTurnResult

    data class Control(val action: VoiceGlobalControl) : QuantityTurnResult
    data object Unrecognized : QuantityTurnResult
}

sealed interface AttributeTurnResult {
    data class Value(val cleanedValue: String) : AttributeTurnResult
    data class Control(val action: VoiceGlobalControl) : AttributeTurnResult
    data object Unrecognized : AttributeTurnResult
}

sealed interface DuplicateTurnResult {
    data class Chosen(val option: ResolutionOption) : DuplicateTurnResult
    data object RepeatPrompt : DuplicateTurnResult
    data object Unrecognized : DuplicateTurnResult
}

sealed interface ConfirmationTurnResult {
    data object Confirmed : ConfirmationTurnResult
    data object Declined : ConfirmationTurnResult
    data object OpenManual : ConfirmationTurnResult
    data object RepeatPrompt : ConfirmationTurnResult
    data object Unrecognized : ConfirmationTurnResult
}


sealed interface NewProductCategoryTurnResult {
    data object AcceptSuggestion : NewProductCategoryTurnResult
    data object NextSuggestion : NewProductCategoryTurnResult
    data class SimilarTo(val reference: String) : NewProductCategoryTurnResult
    data class CategoryHint(val text: String) : NewProductCategoryTurnResult
    data class ParkUnclassified(val isFood: Boolean) : NewProductCategoryTurnResult
    data object OpenManual : NewProductCategoryTurnResult
    data object RepeatPrompt : NewProductCategoryTurnResult
    data object Cancel : NewProductCategoryTurnResult
    data object Unrecognized : NewProductCategoryTurnResult
}
