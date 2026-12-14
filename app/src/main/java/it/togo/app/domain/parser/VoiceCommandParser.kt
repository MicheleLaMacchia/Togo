package it.togo.app.domain.parser

import it.togo.app.domain.model.ProductAttribute
import it.togo.app.domain.model.StandardUnit
import java.text.Normalizer
import java.util.Locale

/**
 * Servizio puro per il parsing di comandi vocali in italiano.
 *
 * Estrae dal testo grezzo:
 * - Nome prodotto (rimuovendo verbi d'azione, articoli determinativi e preposizioni)
 * - Quantità (numeri decimali, parole italiane estese, forme composte "e mezzo", "etti")
 * - Unità (kg, g, etti, l, ml, pezzi/unità, conf, vasetto/barattolo, pentola, ecc.)
 * - Marca (confrontando contro marche predefinite e marche utente note)
 * - Variante (integrale, biologico, intero, senza lattosio, ...)
 * - Conservazione (fresco, surgelato, sottovuoto, ...) senza mutilare la ricerca prodotto
 * - Categoria hint (parole chiave come "latticini", "bevande")
 *
 * Puro dominio: nessuna dipendenza Android, testabile su JVM.
 */
class VoiceCommandParser {

    private data class ProductPhrase(
        val productName: String,
        val variant: String?,
        val categoryHint: String?,
        val brand: String?,
        val condition: String?,
    )

    companion object {
        private val ITALIAN_NUMBERS = mapOf(
            "un" to 1.0, "uno" to 1.0, "una" to 1.0,
            "due" to 2.0, "tre" to 3.0, "quattro" to 4.0,
            "cinque" to 5.0, "sei" to 6.0, "sette" to 7.0,
            "otto" to 8.0, "nove" to 9.0, "dieci" to 10.0,
            "undici" to 11.0, "dodici" to 12.0, "tredici" to 13.0,
            "quattordici" to 14.0, "quindici" to 15.0, "sedici" to 16.0,
            "diciassette" to 17.0, "diciotto" to 18.0, "diciannove" to 19.0,
            "venti" to 20.0, "venticinque" to 25.0, "trenta" to 30.0,
            "quaranta" to 40.0, "cinquanta" to 50.0, "sessanta" to 60.0,
            "settanta" to 70.0, "ottanta" to 80.0, "novanta" to 90.0,
            "cento" to 100.0, "centocinquanta" to 150.0,
            "duecento" to 200.0, "duecentocinquanta" to 250.0,
            "trecento" to 300.0, "quattrocento" to 400.0,
            "cinquecento" to 500.0, "settecentocinquanta" to 750.0,
            "mille" to 1000.0,
            "dozzina" to 12.0,
            "mezzo" to 0.5, "mezza" to 0.5,
        )

        private fun unitRegex(alternation: String): Regex = Regex(
            "(?<![\\p{L}\\p{N}’'])(?:$alternation)(?![\\p{L}\\p{N}’'])",
            RegexOption.IGNORE_CASE,
        )

        private val HECTOGRAM_REGEX = unitRegex("etto|etti|hg")

        private val UNIT_PATTERNS = listOf(
            unitRegex("chilogrammi|chilogrammo|chilos|chili|chilo|kg") to StandardUnit.KILOGRAM,
            HECTOGRAM_REGEX to StandardUnit.GRAM,
            unitRegex("grammo|grammi|g") to StandardUnit.GRAM,
            unitRegex("litro|litri|l") to StandardUnit.LITER,
            unitRegex("millilitro|millilitri|ml") to StandardUnit.MILLILITER,
            unitRegex("unità|unita|pezzo|pezzi|pz") to StandardUnit.PIECE,
            unitRegex("confezione|confezioni|conf|pacco|pacchi") to StandardUnit.PACKAGE,
            unitRegex("barattolo|barattoli|vasetto|vasetti") to StandardUnit.JAR,
            unitRegex("pentola|pentole") to StandardUnit.POT,
            unitRegex("bottiglia|bottiglie|bt") to StandardUnit.BOTTLE,
            unitRegex("lattina|lattine") to StandardUnit.CAN,
            unitRegex("scatola|scatole") to StandardUnit.BOX,
            unitRegex("rotolo|rotoli") to StandardUnit.ROLL,
        )

        private val CATEGORY_KEYWORDS = listOf(
            "latticini", "bevande", "frutta", "verdura", "carne", "pesce",
            "pasta", "riso", "cereali", "surgelati", "dolci", "snack",
            "pane", "formaggi", "yogurt", "uova", "olio", "spezie",
            "detergenti", "igiene", "carta", "casa"
        )

        // Pattern per split multi-prodotto (es. "latte e caffè" → ["latte", "caffè"]),
        // senza spezzare forme composte come "un chilo e mezzo" o "due e mezza".
        private val MULTI_PRODUCT_SPLIT = Regex(
            "\\b(e|ed)\\b(?!\\s+(?:mezzo|mezza)\\b)",
            RegexOption.IGNORE_CASE,
        )

        // Contrazioni apostrofate (es. "l'olio", "dell'acqua", "all'olio", "d'oliva").
        private val ELIDED_ARTICLES_REGEX = Regex(
            "\\b(?:dell|all|nell|sull|l|d)[’']\\s*",
            RegexOption.IGNORE_CASE,
        )

        // Forma elisa "un'arancia" -> "un arancia" così mantiene quantità 1.0 senza apostrofo.
        private val ELIDED_INDEFINITE_REGEX = Regex("\\bun[’']\\s*", RegexOption.IGNORE_CASE)

        // Articoli determinativi completi (word boundary).
        private val DEFINITE_ARTICLES_REGEX = Regex(
            "\\b(il|lo|la|i|gli|le)\\b",
            RegexOption.IGNORE_CASE,
        )

        // Preposizioni articolate (word boundary completo).
        private val PREPOSITIONS_REGEX = Regex(
            "\\b(di|della|delle|degli|dello|dei|del)\\b",
            RegexOption.IGNORE_CASE,
        )

        // Verbi d'azione iniziali/intermedi del comando spesa.
        private val ACTION_VERBS_REGEX = Regex(
            "\\b(compra|aggiungi|metti|prendi|voglio|segna|inserisci)\\b",
            RegexOption.IGNORE_CASE,
        )

        private val HALF_SUFFIX_REGEX = Regex("\\be\\s+(mezzo|mezza)\\b", RegexOption.IGNORE_CASE)

        private val ITALIAN_NUMBER_WORDS_REGEX = Regex(
            "\\b(" + ITALIAN_NUMBERS.keys
                .sortedByDescending { it.length }
                .joinToString("|") + ")\\b",
            RegexOption.IGNORE_CASE,
        )

        private val VARIANT_PHRASES = listOf(
            "parzialmente scremato",
            "parzialmente scremata",
            "senza lattosio",
            "senza glutine",
            "senza zucchero",
            "senza zuccheri",
            "senza sale",
            "biologico",
            "biologica",
            "integrale",
            "integrali",
            "scremato",
            "scremata",
            "vegetale",
            "vegetali",
            "intero",
            "intera",
            "classico",
            "classica",
            "light",
            "bio",
        )

        private val VARIANT_REGEX = Regex(
            "\\b(" + VARIANT_PHRASES.joinToString("|") { it.replace(" ", "\\s+") } + ")\\b",
            RegexOption.IGNORE_CASE,
        )

        private val CONDITION_MAP = linkedMapOf(
            "sottovuoto" to "sottovuoto",
            "sott'olio" to "sottolio",
            "sott’olio" to "sottolio",
            "sottolio" to "sottolio",
            "surgelato" to "surgelato",
            "surgelata" to "surgelato",
            "surgelati" to "surgelato",
            "surgelate" to "surgelato",
            "fresco" to "fresco",
            "fresca" to "fresco",
            "freschi" to "fresco",
            "fresche" to "fresco",
            "affettato" to "affettato",
            "affettata" to "affettato",
            "affettati" to "affettato",
            "affettate" to "affettato",
            "macinato" to "macinato",
            "macinata" to "macinato",
            "macinati" to "macinato",
            "macinate" to "macinato",
            "grattugiato" to "grattugiato",
            "grattugiata" to "grattugiato",
            "pronto" to "pronto",
            "pronta" to "pronto",
            "pronti" to "pronto",
            "pronte" to "pronto",
        )

        private val CONDITION_REGEX = Regex(
            "\\b(" + CONDITION_MAP.keys.joinToString("|") { Regex.escape(it) } + ")\\b",
            RegexOption.IGNORE_CASE,
        )

        private val WHITESPACE_REGEX = Regex("\\s+")
    }

    /**
     * Parsing di un comando vocale.
     *
     * @param rawText Testo grezzo dal riconoscimento vocale
     * @param knownBrands Marche note (predefinite + utente) per riconoscimento opzionale
     * @return ParsedCommand con campi estratti
     */
    fun parse(
        rawText: String,
        knownBrands: Collection<String> = emptyList(),
    ): ParsedCommand {
        val normalized = normalize(rawText)
        if (normalized.isBlank()) {
            return ParsedCommand(
                productName = "",
                confidence = 0.0,
                needsClarification = true,
            )
        }

        val cleanedContractions = stripElidedArticles(normalized)

        // MVP: split multi-prodotto su "e" non seguito da "mezzo/mezza" e usa il primo
        val singleProductText = MULTI_PRODUCT_SPLIT.split(cleanedContractions)
            .firstOrNull()
            ?.trim()
            ?: cleanedContractions

        val isHectogram = HECTOGRAM_REGEX.containsMatchIn(singleProductText)
        val rawQuantity = extractQuantity(singleProductText)
        val unit = extractUnit(singleProductText)
        val effectiveQuantity = when {
            isHectogram -> (rawQuantity ?: 1.0) * 100.0
            else -> rawQuantity
        }

        val allKnownBrands = (ProductAttribute.defaultBrands + knownBrands)
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinctBy { foldAccents(it) }
            .sortedByDescending { it.length }

        val phrase = extractProductPhrase(
            text = singleProductText,
            quantity = rawQuantity,
            unit = unit,
            knownBrands = allKnownBrands,
        )

        val confidence = computeConfidence(phrase.productName, effectiveQuantity, unit, phrase.categoryHint)
        val needsClarification = effectiveQuantity != null && unit == null

        return ParsedCommand(
            productName = phrase.productName,
            quantity = effectiveQuantity,
            unit = unit,
            variant = phrase.variant,
            categoryHint = phrase.categoryHint,
            confidence = confidence,
            needsClarification = needsClarification,
            brand = phrase.brand,
            condition = phrase.condition,
        )
    }

    /**
     * Normalizzazione: lowercase, trim e rimozione della punteggiatura finale.
     * Preserva gli accenti (no NFKD accent-folding sul nome prodotto).
     */
    private fun normalize(text: String): String =
        text.lowercase(Locale.ROOT).trim().trimEnd('.', ',', ';', ':', '!', '?')

    private fun stripElidedArticles(text: String): String {
        val noElidedDef = ELIDED_ARTICLES_REGEX.replace(text, " ")
        val noElidedIndef = ELIDED_INDEFINITE_REGEX.replace(noElidedDef, "un ")
        return collapseSpaces(noElidedIndef)
    }

    /** Estrae quantità (numeri decimali, parole italiane estese e suffisso "e mezzo/mezza") */
    private fun extractQuantity(text: String): Double? {
        val hasHalfSuffix = HALF_SUFFIX_REGEX.containsMatchIn(text)
        val numberRegex = Regex("(\\d+[.,]?\\d*)")
        val match = numberRegex.find(text)
        if (match != null) {
            val base = match.value.replace(',', '.').toDoubleOrNull() ?: return null
            return if (hasHalfSuffix && match.value.none { it == '.' || it == ',' }) base + 0.5 else base
        }

        for ((word, value) in ITALIAN_NUMBERS) {
            val regex = Regex("\\b$word\\b", RegexOption.IGNORE_CASE)
            if (regex.containsMatchIn(text)) {
                return if (hasHalfSuffix && value >= 1.0 && word != "mezzo" && word != "mezza") {
                    value + 0.5
                } else {
                    value
                }
            }
        }

        return null
    }

    /** Estrae unità di misura (mappa pattern regex → StandardUnit) */
    private fun extractUnit(text: String): StandardUnit? {
        for ((regex, unit) in UNIT_PATTERNS) {
            if (regex.containsMatchIn(text)) {
                return unit
            }
        }
        return null
    }

    private fun extractProductPhrase(
        text: String,
        quantity: Double?,
        unit: StandardUnit?,
        knownBrands: List<String>,
    ): ProductPhrase {
        var remaining = text

        if (unit != null) {
            for ((regex, _) in UNIT_PATTERNS) {
                remaining = regex.replace(remaining, " ")
            }
        }

        if (quantity != null || unit == StandardUnit.GRAM) {
            remaining = HALF_SUFFIX_REGEX.replace(remaining, " ")
            remaining = remaining.replace(Regex("\\d+[.,]?\\d*"), " ")
            remaining = ITALIAN_NUMBER_WORDS_REGEX.replace(remaining, " ")
        }

        remaining = PREPOSITIONS_REGEX.replace(remaining, " ")
        remaining = DEFINITE_ARTICLES_REGEX.replace(remaining, " ")
        remaining = ACTION_VERBS_REGEX.replace(remaining, " ")
        remaining = collapseSpaces(remaining)

        val tokens = remaining.split(' ').filter { it.isNotBlank() }
        val categoryHint: String?
        if (tokens.size > 1 && tokens.last().lowercase(Locale.ROOT) in CATEGORY_KEYWORDS) {
            categoryHint = tokens.last().lowercase(Locale.ROOT)
            remaining = tokens.dropLast(1).joinToString(" ")
        } else {
            categoryHint = CATEGORY_KEYWORDS.firstOrNull { keyword ->
                Regex("\\b${Regex.escape(keyword)}\\b", RegexOption.IGNORE_CASE)
                    .containsMatchIn(remaining)
            }
        }

        val (afterBrand, brand) = extractBrand(remaining, knownBrands)
        val condition = extractCondition(afterBrand)
        val (productName, variant) = extractVariant(afterBrand)

        return ProductPhrase(
            productName = productName,
            variant = variant,
            categoryHint = categoryHint,
            brand = brand,
            condition = condition,
        )
    }

    private fun extractBrand(
        text: String,
        knownBrands: List<String>,
    ): Pair<String, String?> {
        if (knownBrands.isEmpty() || text.isBlank()) return text to null
        val foldedText = foldAccents(text)
        for (brand in knownBrands) {
            val foldedBrand = foldAccents(brand)
            if (foldedBrand.length < 2) continue
            val regex = Regex("\\b${Regex.escape(foldedBrand)}\\b", RegexOption.IGNORE_CASE)
            val match = regex.find(foldedText) ?: continue
            val stripped = removeSpanMatchingWords(text, foldedBrand)
            if (stripped.isNotBlank()) {
                return stripped to capitalizeFirstWord(brand)
            }
        }
        return text to null
    }

    private fun removeSpanMatchingWords(text: String, foldedTarget: String): String {
        val targetWords = foldedTarget.split(WHITESPACE_REGEX).filter { it.isNotBlank() }
        val words = text.split(WHITESPACE_REGEX).filter { it.isNotBlank() }
        if (targetWords.isEmpty() || words.size <= targetWords.size) return text
        for (i in 0..(words.size - targetWords.size)) {
            val sliceMatch = targetWords.indices.all { offset ->
                foldAccents(words[i + offset]) == targetWords[offset]
            }
            if (sliceMatch) {
                val kept = words.filterIndexed { idx, _ -> idx < i || idx >= i + targetWords.size }
                return kept.joinToString(" ")
            }
        }
        return text
    }

    private fun extractCondition(text: String): String? {
        val match = CONDITION_REGEX.find(text) ?: return null
        return CONDITION_MAP[match.value.lowercase(Locale.ROOT)]
    }

    private fun extractVariant(text: String): Pair<String, String?> {
        val matches = VARIANT_REGEX.findAll(text).toList()
        if (matches.isEmpty()) return text to null

        val withoutVariant = buildString {
            var last = 0
            for (match in matches) {
                append(text, last, match.range.first)
                last = match.range.last + 1
            }
            append(text, last, text.length)
        }.let(::collapseSpaces)

        if (withoutVariant.isBlank()) return text to null

        val variant = matches
            .map { it.value.lowercase(Locale.ROOT) }
            .distinct()
            .joinToString(" ")
            .let(::capitalizeFirstWord)

        return withoutVariant to variant
    }

    private fun foldAccents(raw: String): String {
        val decomposed = Normalizer.normalize(raw.trim().lowercase(Locale.ROOT), Normalizer.Form.NFKD)
        return buildString(decomposed.length) {
            for (ch in decomposed) {
                val type = Character.getType(ch)
                if (type != Character.NON_SPACING_MARK.toInt() &&
                    type != Character.COMBINING_SPACING_MARK.toInt() &&
                    type != Character.ENCLOSING_MARK.toInt()
                ) {
                    append(ch)
                }
            }
        }
    }

    private fun collapseSpaces(text: String): String =
        WHITESPACE_REGEX.replace(text, " ").trim()

    private fun capitalizeFirstWord(text: String): String {
        val collapsed = collapseSpaces(text)
        if (collapsed.isEmpty()) return ""
        val firstLetter = collapsed.indexOfFirst { it.isLetter() }
        if (firstLetter < 0) return collapsed
        return collapsed.substring(0, firstLetter) +
            collapsed[firstLetter].uppercaseChar() +
            collapsed.substring(firstLetter + 1)
    }

    private fun computeConfidence(
        productName: String,
        quantity: Double?,
        unit: StandardUnit?,
        categoryHint: String?
    ): Double {
        if (productName.isBlank()) return 0.0

        var score = 0.8
        if (quantity != null) score += 0.1
        if (unit != null) score += 0.1
        if (categoryHint != null) score += 0.05

        return score.coerceIn(0.0, 1.0)
    }
}