package it.togo.app.domain.voice

import it.togo.app.domain.catalog.ProductNameNormalizer
import it.togo.app.domain.model.CanonicalProduct
import it.togo.app.domain.model.ResolutionOption
import it.togo.app.domain.model.StandardUnit
import it.togo.app.domain.parser.VoiceCommandParser

/**
 * Parser deterministico e offline delle risposte conversazionali italiane nei
 * singoli turni della macchina a stati [VoiceDialogEngine].
 */
class VoiceTurnParser(
    private val commandParser: VoiceCommandParser = VoiceCommandParser(),
) {

    fun parseNewProductCategoryTurn(raw: String): NewProductCategoryTurnResult {
        val norm = normalizeControlText(raw)
        if (norm.isBlank()) return NewProductCategoryTurnResult.Unrecognized
        if (norm in setOf("annulla", "esci", "chiudi", "fermati", "stop", "lascia stare"))
            return NewProductCategoryTurnResult.Cancel
        if (norm in setOf("a mano", "manuale", "scrivo io", "inserisci a mano", "apri scheda"))
            return NewProductCategoryTurnResult.OpenManual
        if (norm in setOf("ripeti", "non ho sentito", "come"))
            return NewProductCategoryTurnResult.RepeatPrompt
        if (norm.contains("non alimentar")) return NewProductCategoryTurnResult.ParkUnclassified(false)
        if (norm in setOf("da classificare", "classifica dopo", "non so", "non lo so", "salta", "metti in altro", "altri acquisti"))
            return NewProductCategoryTurnResult.ParkUnclassified(true)
        if (norm in setOf("si", "confermo", "ok", "okay", "va bene", "esatto", "certo", "perfetto", "aggiungi", "crea", "procedi"))
            return NewProductCategoryTurnResult.AcceptSuggestion
        if (norm in setOf("altra", "altro", "prossima", "successiva", "cambia", "no", "non e questa", "no altra"))
            return NewProductCategoryTurnResult.NextSuggestion
        val similar = Regex("^(?:simile (?:a|al|alla|ai|alle|agli)|come(?: il| la| i| le| gli)?|stessa categoria di) (.+)$")
            .matchEntire(norm)
        if (similar != null) return NewProductCategoryTurnResult.SimilarTo(similar.groupValues[1])
        val hint = norm.replace(Regex("^(?:(?:no|in|nel|nella|reparto|categoria|mettilo in|va in) )+"), "").trim()
        return if (hint.isEmpty()) NewProductCategoryTurnResult.Unrecognized else NewProductCategoryTurnResult.CategoryHint(hint)
    }

    fun parseDisambiguationChoice(
        raw: String,
        candidates: List<CanonicalProduct>,
        knownBrands: Collection<String> = emptyList(),
    ): DisambiguationTurnResult {
        val norm = normalizeControlText(raw)
        if (norm.isEmpty()) return DisambiguationTurnResult.Unrecognized

        if (isCancelPhrase(norm)) return DisambiguationTurnResult.Cancel
        if (isRepeatPhrase(norm)) return DisambiguationTurnResult.RepeatPrompt
        if (isNewProductOrManualPhrase(norm) || isNoneChoicePhrase(norm)) {
            return DisambiguationTurnResult.NewProduct
        }

        val visible = candidates.take(MAX_VISIBLE_DISAMBIGUATION_CANDIDATES)
        if (visible.isEmpty()) return DisambiguationTurnResult.NewProduct

        extractOrdinalSelection(norm, visible.size)?.let { (index, trailingRaw) ->
            val candidate = visible[index]
            val trailingCmd = trailingRaw
                ?.takeIf { it.isNotBlank() }
                ?.let { commandParser.parse(it, knownBrands) }
            return DisambiguationTurnResult.Selected(candidate, trailingCmd)
        }

        // Match esatto sul nome normalizzato
        visible.firstOrNull { ProductNameNormalizer.normalize(it.name) == norm }?.let { exact ->
            return DisambiguationTurnResult.Selected(exact, null)
        }

        // Prova a separare nome/keyword dal comando completo (es. "pizza surgelata 2 buitoni")
        val parsed = commandParser.parse(raw, knownBrands)
        val searchCandidateText = normalizeControlText(
            listOfNotNull(parsed.productName, parsed.variant).joinToString(" "),
        ).ifBlank { norm }

        visible.firstOrNull { ProductNameNormalizer.normalize(it.name) == searchCandidateText }?.let { exact ->
            return DisambiguationTurnResult.Selected(exact, parsed)
        }

        // Match univoco per token significativi presenti in uno solo dei candidati
        val queryTokens = meaningfulTokens(searchCandidateText)
        if (queryTokens.isNotEmpty()) {
            val matched = visible.filter { candidate ->
                val normName = ProductNameNormalizer.normalize(candidate.name)
                val nameTokens = meaningfulTokens(normName).toSet()
                queryTokens.all { qToken ->
                    normName.contains(qToken) || nameTokens.any { it.startsWith(qToken) || qToken.startsWith(it) }
                }
            }
            if (matched.size == 1) {
                return DisambiguationTurnResult.Selected(
                    product = matched.single(),
                    trailingCommand = parsed.takeIf { it.quantity != null || it.unit != null || !it.brand.isNullOrBlank() },
                )
            }
        }

        return DisambiguationTurnResult.Unrecognized
    }

    fun parseQuantityTurn(
        raw: String,
        compatibleUnits: List<StandardUnit>,
        knownBrands: Collection<String> = emptyList(),
    ): QuantityTurnResult {
        val norm = normalizeControlText(raw)
        if (norm.isEmpty()) return QuantityTurnResult.Unrecognized

        detectGlobalControl(norm)?.let { return QuantityTurnResult.Control(it) }

        val cleanedInput = stripLeadingQuantityFillers(raw)
        val parsed = commandParser.parse(cleanedInput, knownBrands)

        val quantity = parsed.quantity ?: inferImplicitSingleUnitQuantity(norm)
        val unit = parsed.unit

        if (quantity != null && quantity.isFinite() && quantity > 0.0) {
            val resolvedUnit = unit ?: defaultPieceOrFallback(compatibleUnits)
            if (resolvedUnit !in compatibleUnits) {
                return QuantityTurnResult.IncompatibleUnit(
                    quantity = quantity,
                    spokenUnit = resolvedUnit,
                    compatibleUnits = compatibleUnits,
                )
            }
            return QuantityTurnResult.Parsed(
                quantity = quantity,
                unit = resolvedUnit,
                bonusBrand = parsed.brand,
                bonusCondition = parsed.condition,
            )
        }

        return QuantityTurnResult.Unrecognized
    }

    fun parseAttributeTurn(
        raw: String,
        kind: AttributeFieldKind,
        knownBrands: Collection<String> = emptyList(),
        conditionOptions: List<String> = emptyList(),
    ): AttributeTurnResult {
        val norm = normalizeControlText(raw)
        if (norm.isEmpty()) return AttributeTurnResult.Unrecognized

        detectGlobalControl(norm)?.let { return AttributeTurnResult.Control(it) }

        return when (kind) {
            AttributeFieldKind.BRAND -> {
                val cleaned = stripLeadingPrefixes(raw, BRAND_PREFIXES).trim()
                if (cleaned.isEmpty() || isSkipPhrase(normalizeControlText(cleaned))) {
                    return if (isSkipPhrase(normalizeControlText(cleaned))) {
                        AttributeTurnResult.Control(VoiceGlobalControl.SKIP_FIELD)
                    } else {
                        AttributeTurnResult.Unrecognized
                    }
                }
                val matchedKnown = knownBrands.firstOrNull {
                    ProductNameNormalizer.normalize(it) == ProductNameNormalizer.normalize(cleaned)
                }
                val value = matchedKnown ?: ProductNameNormalizer.capitalizeFirstWord(cleaned)
                if (value.any { it.isLetterOrDigit() }) {
                    AttributeTurnResult.Value(value)
                } else {
                    AttributeTurnResult.Unrecognized
                }
            }

            AttributeFieldKind.VARIANT -> {
                val cleaned = stripLeadingPrefixes(raw, VARIANT_PREFIXES).trim()
                if (cleaned.isEmpty() || isSkipPhrase(normalizeControlText(cleaned))) {
                    return if (isSkipPhrase(normalizeControlText(cleaned))) {
                        AttributeTurnResult.Control(VoiceGlobalControl.SKIP_FIELD)
                    } else {
                        AttributeTurnResult.Unrecognized
                    }
                }
                val value = ProductNameNormalizer.capitalizeFirstWord(cleaned)
                if (value.any { it.isLetterOrDigit() }) {
                    AttributeTurnResult.Value(value)
                } else {
                    AttributeTurnResult.Unrecognized
                }
            }

            AttributeFieldKind.CONDITION -> {
                val cleaned = stripLeadingPrefixes(raw, CONDITION_PREFIXES).trim()
                val cleanedNorm = normalizeControlText(cleaned)
                if (cleanedNorm.isEmpty()) return AttributeTurnResult.Unrecognized
                if (isSkipPhrase(cleanedNorm)) {
                    return AttributeTurnResult.Control(VoiceGlobalControl.SKIP_FIELD)
                }

                // Supporta scelta ordinale anche sulle opzioni di conservazione
                extractOrdinalSelection(cleanedNorm, conditionOptions.size)?.let { (idx, _) ->
                    return AttributeTurnResult.Value(conditionOptions[idx])
                }

                val matchedOption = matchConditionOption(cleanedNorm, conditionOptions)
                if (matchedOption != null) {
                    AttributeTurnResult.Value(matchedOption)
                } else {
                    AttributeTurnResult.Unrecognized
                }
            }
        }
    }

    fun parseDuplicateChoice(raw: String): DuplicateTurnResult {
        val norm = normalizeControlText(raw)
        if (norm.isEmpty()) return DuplicateTurnResult.Unrecognized

        if (isRepeatPhrase(norm)) return DuplicateTurnResult.RepeatPrompt

        if (isCancelPhrase(norm) || isDeclinePhrase(norm)) {
            return DuplicateTurnResult.Chosen(ResolutionOption.CANCEL)
        }

        // Negations and alternatives require clarification before any write.
        if (norm.split(' ').any { it in setOf("non", "senza", "o", "oppure", "ma") }) {
            return DuplicateTurnResult.Unrecognized
        }

        val separate = SEPARATE_KEYWORDS.any { containsKeyword(norm, it) }
        val replace = REPLACE_KEYWORDS.any { containsKeyword(norm, it) }
        val sum = SUM_KEYWORDS.any { containsKeyword(norm, it) } && !separate
        if (listOf(separate, replace, sum).count { it } > 1) return DuplicateTurnResult.Unrecognized

        // Controllo "a parte / separato" prima di "aggiungi" per evitare ambiguità su "aggiungilo a parte"
        if (separate) {
            return DuplicateTurnResult.Chosen(ResolutionOption.SEPARATE)
        }

        if (replace) {
            return DuplicateTurnResult.Chosen(ResolutionOption.REPLACE)
        }

        if (sum) {
            return DuplicateTurnResult.Chosen(ResolutionOption.SUM)
        }

        return DuplicateTurnResult.Unrecognized
    }

    fun parseConfirmationChoice(raw: String): ConfirmationTurnResult {
        val norm = normalizeControlText(raw)
        if (norm.isEmpty()) return ConfirmationTurnResult.Unrecognized

        if (isRepeatPhrase(norm)) return ConfirmationTurnResult.RepeatPrompt

        if (isManualEditOrNewProduct(norm)) {
            return ConfirmationTurnResult.OpenManual
        }
        if (isCancelPhrase(norm) || isDeclinePhrase(norm)) {
            return ConfirmationTurnResult.Declined
        }
        if (norm in AFFIRMATIVE_PHRASES) {
            return ConfirmationTurnResult.Confirmed
        }
        return ConfirmationTurnResult.Unrecognized
    }

    internal fun detectGlobalControl(norm: String): VoiceGlobalControl? {
        if (isRepeatPhrase(norm)) return VoiceGlobalControl.REPEAT_PROMPT
        if (isCancelPhrase(norm)) return VoiceGlobalControl.CANCEL_SESSION
        if (isNewProductOrManualPhrase(norm)) return VoiceGlobalControl.OPEN_MANUAL
        if (isFinishEarlyPhrase(norm)) return VoiceGlobalControl.FINISH_EARLY
        if (isSkipPhrase(norm)) return VoiceGlobalControl.SKIP_FIELD
        return null
    }

    private fun isRepeatPhrase(norm: String): Boolean =
        norm in REPEAT_PHRASES ||
            norm.startsWith("ripeti ") ||
            norm.startsWith("non ho sentito")

    private fun isCancelPhrase(norm: String): Boolean =
        norm in CANCEL_PHRASES ||
            norm.startsWith("annulla ") ||
            norm.startsWith("lascia perdere") ||
            norm.startsWith("lascia stare")

    private fun isFinishEarlyPhrase(norm: String): Boolean =
        norm in FINISH_PHRASES ||
            norm.startsWith("basta cosi") ||
            norm.startsWith("aggiungi subito") ||
            norm.startsWith("va bene cosi")

    private fun isSkipPhrase(norm: String): Boolean =
        norm in SKIP_PHRASES ||
            norm.startsWith("salta ") ||
            norm.startsWith("no grazie") ||
            norm.startsWith("nessuna ") ||
            norm.startsWith("nessuno ")

    private fun isNewProductOrManualPhrase(norm: String): Boolean =
        norm in MANUAL_PHRASES ||
            norm == "crea" ||
            norm == "crea nuovo" ||
            norm.startsWith("crea nuovo ") ||
            norm.contains("inserisci a mano") ||
            norm.contains("aggiungi a mano") ||
            norm.contains("nuovo prodotto")

    private fun isManualEditOrNewProduct(norm: String): Boolean =
        isNewProductOrManualPhrase(norm) || norm == "nuovo"

    private fun isNoneChoicePhrase(norm: String): Boolean =
        norm in setOf("nuovo", "crea", "crea nuovo", "nessuno", "nessuna", "nessuno di questi", "nessuna di queste", "altro")

    private fun isDeclinePhrase(norm: String): Boolean =
        norm in DECLINE_PHRASES ||
            norm.startsWith("no ") ||
            norm.endsWith(" no")

    private fun extractOrdinalSelection(
        norm: String,
        candidateCount: Int,
    ): Pair<Int, String?>? {
        ORDINAL_PREFIX_REGEX.matchEntire(norm)?.let { match ->
            val word = match.groupValues[1]
            val trailing = match.groupValues[2].trim().ifBlank { null }
            val index = ORDINAL_INDEX[word]
            if (index != null && index < candidateCount) {
                return index to trailing
            }
        }
        CARDINAL_ONLY_INDEX[norm]?.let { index ->
            if (index < candidateCount) return index to null
        }
        return null
    }

    private fun inferImplicitSingleUnitQuantity(norm: String): Double? {
        val tokens = norm.split(' ').filter { it.isNotBlank() }
        if (tokens.size == 1 && tokens.single() in BARE_SINGULAR_UNITS) {
            return 1.0
        }
        return null
    }

    private fun defaultPieceOrFallback(compatibleUnits: List<StandardUnit>): StandardUnit =
        if (StandardUnit.PIECE in compatibleUnits) {
            StandardUnit.PIECE
        } else {
            compatibleUnits.firstOrNull() ?: StandardUnit.PIECE
        }

    private fun stripLeadingQuantityFillers(raw: String): String {
        var result = raw.trim()
        for (prefix in QUANTITY_FILLER_PREFIXES) {
            if (result.lowercase().startsWith(prefix)) {
                result = result.substring(prefix.length).trim()
                break
            }
        }
        return result
    }

    private fun stripLeadingPrefixes(raw: String, prefixes: List<String>): String {
        val collapsed = raw.trim().replace(WHITESPACE, " ")
        val lower = collapsed.lowercase()
        for (prefix in prefixes) {
            if (lower.startsWith(prefix)) {
                return collapsed.substring(prefix.length).trim()
            }
        }
        return collapsed
    }

    private fun matchConditionOption(cleanedNorm: String, options: List<String>): String? {
        if (options.isEmpty()) return null
        // Match diretto o prefisso significativo
        options.firstOrNull { ProductNameNormalizer.normalize(it) == cleanedNorm }?.let { return it }

        // Stem di almeno 5 caratteri (gestisce "surgelata" -> "Surgelato", "fresca" -> "Fresco", "secca" -> "Secco")
        val inputTokens = cleanedNorm.split(' ').filter { it.length >= 4 }
        options.firstOrNull { opt ->
            val optNorm = ProductNameNormalizer.normalize(opt)
            if (optNorm.contains(cleanedNorm) || cleanedNorm.contains(optNorm)) {
                return@firstOrNull true
            }
            val optStem = optNorm.take(5)
            inputTokens.any { token ->
                token.take(5) == optStem || (optNorm.contains("lunga conservazione") && token in setOf("lunga", "uht"))
            }
        }?.let { return it }

        if (cleanedNorm.startsWith("congelat") || cleanedNorm.startsWith("freezer")) {
            options.firstOrNull {
                val optNorm = ProductNameNormalizer.normalize(it)
                optNorm.contains("surgelat") || optNorm.contains("congelat")
            }?.let { return it }
        }
        return null
    }

    private fun meaningfulTokens(norm: String): List<String> =
        norm.split(' ')
            .filter { it.length >= 2 && it !in STOPWORDS }

    private fun containsKeyword(norm: String, keyword: String): Boolean =
        Regex("(?<![\\p{L}\\p{N}])${Regex.escape(keyword)}(?![\\p{L}\\p{N}])")
            .containsMatchIn(norm)

    private fun normalizeControlText(raw: String): String {
        val normalized = ProductNameNormalizer.normalize(raw)
        return NON_ALNUM_OR_SPACE.replace(normalized, " ")
            .replace(WHITESPACE, " ")
            .trim()
    }

    companion object {
        const val MAX_VISIBLE_DISAMBIGUATION_CANDIDATES = 5

        private val WHITESPACE = Regex("\\s+")
        private val NON_ALNUM_OR_SPACE = Regex("[^\\p{L}\\p{N}\\s]")

        private val ORDINAL_INDEX = mapOf(
            "primo" to 0, "prima" to 0, "1" to 0,
            "secondo" to 1, "seconda" to 1, "2" to 1,
            "terzo" to 2, "terza" to 2, "3" to 2,
            "quarto" to 3, "quarta" to 3, "4" to 3,
            "quinto" to 4, "quinta" to 4, "5" to 4,
        )

        private val CARDINAL_ONLY_INDEX = mapOf(
            "1" to 0, "uno" to 0, "una" to 0, "numero 1" to 0, "numero uno" to 0, "opzione 1" to 0, "opzione uno" to 0,
            "2" to 1, "due" to 1, "numero 2" to 1, "numero due" to 1, "opzione 2" to 1, "opzione due" to 1,
            "3" to 2, "tre" to 2, "numero 3" to 2, "numero tre" to 2, "opzione 3" to 2, "opzione tre" to 2,
            "4" to 3, "quattro" to 3, "numero 4" to 3, "numero quattro" to 3, "opzione 4" to 3, "opzione quattro" to 3,
            "5" to 4, "cinque" to 4, "numero 5" to 4, "numero cinque" to 4, "opzione 5" to 4, "opzione cinque" to 4,
        )

        private val ORDINAL_PREFIX_REGEX = Regex(
            "^(?:(?:il|la|numero|opzione)\\s+)?(primo|prima|secondo|seconda|terzo|terza|quarto|quarta|quinto|quinta)(?:\\s+(.*))?$"
        )

        private val BARE_SINGULAR_UNITS = setOf(
            "pezzo", "unita", "confezione", "pacco", "scatola",
            "bottiglia", "lattina", "barattolo", "vasetto", "rotolo", "flacone",
            "mazzo", "busta", "chilo", "chilogrammo", "etto", "litro",
        )

        private val QUANTITY_FILLER_PREFIXES = listOf(
            "ne voglio ", "prendine ", "mettine ", "mettici ", "aggiungi ", "direi ", "circa ",
        )

        private val BRAND_PREFIXES = listOf(
            "di marca ", "della marca ", "la marca e ", "la marca ", "marca ",
            "preferisco ", "prendo ", "della ", "dello ", "del ", "dei ",
        )

        private val VARIANT_PREFIXES = listOf(
            "di variante ", "variante ", "al gusto di ", "al gusto ", "gusto ", "tipo ", "aroma ",
        )

        private val CONDITION_PREFIXES = listOf(
            "conservazione ", "stato ", "modalita ", "lo preferisco ", "la preferisco ", "preferisco ",
        )

        private val REPEAT_PHRASES = setOf(
            "ripeti", "ripeti per favore", "non ho sentito", "come",
            "come scusa", "scusa come", "puoi ripetere", "che hai detto", "cos hai detto",
        )

        private val CANCEL_PHRASES = setOf(
            "annulla", "annulla tutto", "esci", "chiudi", "chiudi tutto",
            "fermati", "ferma", "lascia perdere", "lascia stare",
            "niente lascia stare", "stop",
        )

        private val FINISH_PHRASES = setOf(
            "basta", "basta cosi", "fatto", "fine", "termina", "concludi",
            "solo cosi", "va bene cosi", "cosi", "aggiungi", "aggiungilo",
            "aggiungi subito", "conferma subito",
            "aggiungilo cosi", "aggiungila cosi", "chiudi e salva",
        )

        private val SKIP_PHRASES = setOf(
            "salta", "salta questo", "salta pure", "prossimo", "avanti", "passa",
            "no", "no grazie", "nessuna", "nessuno", "nessun",
            "nessuna marca", "nessuna variante", "niente", "nulla",
            "senza", "senza marca", "senza variante", "indifferente",
            "qualsiasi", "non importa", "non so", "non lo so",
        )

        private val MANUAL_PHRASES = setOf(
            "inserisci a mano", "aggiungi a mano", "a mano",
            "manuale", "inserimento manuale", "apri scheda",
            "crea prodotto", "nuovo prodotto", "crea", "crea nuovo",
        )

        private val DECLINE_PHRASES = setOf(
            "no", "no grazie", "niente", "non aggiungerlo", "non aggiungerla",
            "non aggiungere", "non confermo", "sbagliato",
        )

        private val AFFIRMATIVE_PHRASES = setOf(
            "si", "ok", "okay", "certo", "certamente", "esatto", "confermo", "conferma",
            "va bene", "d accordo", "aggiungi", "aggiungilo", "aggiungila",
            "procedi", "perfetto", "vai", "sicuro", "benissimo",
            "si grazie", "si confermo", "si vai", "ok vai", "si va bene", "confermo vai",
            "certo aggiungi", "confermo aggiungi", "esatto aggiungi",
        )

        private val SEPARATE_KEYWORDS = listOf(
            "a parte", "separa", "separato", "separata", "separati",
            "nuova riga", "nuova voce", "entrambe",
            "un altro", "un altra", "duplica", "come nuovo",
        )

        private val REPLACE_KEYWORDS = listOf(
            "sostituisci", "sostituire", "sostituiscilo", "sostituiscila", "cambia",
            "aggiorna", "rimpiazza", "sovrascrivi",
        )

        private val SUM_KEYWORDS = listOf(
            "somma", "sommare", "sommale", "sommali", "aggiungi",
            "unisci", "cumula", "insieme", "aumenta",
        )

        private val STOPWORDS = setOf(
            "il", "lo", "la", "i", "gli", "le", "di", "del", "della",
            "dei", "degli", "delle", "a", "da", "in", "con", "per", "su",
        )
    }
}
