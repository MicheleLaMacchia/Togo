package it.togo.app.domain.model

/**
 * Livello di confidenza della proposta di categoria generata offline da
 * [it.togo.app.domain.category.CategorySuggestionEngine].
 */
enum class SuggestionConfidence {
    HIGH,
    MEDIUM,
    LOW,
}

/**
 * Segnale principale che ha determinato una [CategorySuggestion].
 */
enum class SuggestionReason {
    SEMANTIC_LEXICON,
    CATALOG_PRODUCT_MATCH,
    TAXONOMY_NAME_MATCH,
    USER_HISTORY_OR_RULE,
    CONTEXT_MODIFIER,
}

/**
 * Singola proposta di categoria (`L1 › L2 › L3`) con confidenza, punteggio
 * normalizzato (`0.0..1.0`) e fino a 3 prodotti di esempio già presenti in quell'L3.
 */
data class CategorySuggestion(
    val level1Id: Long,
    val level1Name: String,
    val level2Id: Long,
    val level2Name: String,
    val level3Id: Long,
    val level3Name: String,
    val confidence: SuggestionConfidence,
    val score: Double,
    val reason: SuggestionReason,
    val exampleProducts: List<String> = emptyList(),
)

/**
 * Risultato ordinato delle proposte categoria per una query prodotto.
 *
 * [suggestions] contiene al massimo 3 candidati distinti per `level3Id`, ordinati
 * per `score` decrescente. [topConfidence] è [SuggestionConfidence.LOW] se la
 * lista è vuota.
 */
data class CategorySuggestionResult(
    val query: String,
    val suggestions: List<CategorySuggestion>,
    val topConfidence: SuggestionConfidence,
)
