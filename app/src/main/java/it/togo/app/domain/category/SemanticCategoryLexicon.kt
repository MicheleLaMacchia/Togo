package it.togo.app.domain.category

import it.togo.app.domain.catalog.ProductNameNormalizer

/**
 * Lessico semantico offline italiano e regole di contesto per [CategorySuggestionEngine].
 *
 * Tutti i target sono espressi esclusivamente tramite nome canonico di Livello 3
 * (mai tramite ID numerici hardcoded), risolti dinamicamente sulla tassonomia caricata.
 */
object SemanticCategoryLexicon {

    const val FOOD_UNCLASSIFIED_LEVEL3_NAME = "Alimentari da classificare"
    const val NON_FOOD_UNCLASSIFIED_LEVEL3_NAME = "Non alimentari da classificare"

    enum class ContextModifierKind {
        FROZEN,
        FRESH,
        CANNED_OR_JARRED,
        DRIED,
        NON_FOOD_CLEANING,
        NON_FOOD_PERSONAL,
        NON_FOOD_HOME,
        PET,
        BABY,
    }

    enum class CategoryTrait {
        VEGETABLE,
        LEGUME,
        POTATO,
        FRUIT,
        HERB,
        MUSHROOM,
        MEAT,
        BURGER_MEAT,
        FISH,
        SEAFOOD,
        PIZZA,
        PASTA_RIPIENA,
        PASTA_FRESCA,
        PASTA_SECCA,
        BREAKFAST_PASTRY,
        DAIRY_MILK,
        DAIRY_CHEESE,
        TOMATO,
        OLIVE_CAPPER,
        SOUP_READY,
        SAVORY_PASTRY,
        FOOD_GENERAL,
        NON_FOOD,
    }

    data class LexiconEntry(
        val terms: Set<String>,
        val targetLevel3Name: String,
        val exactWeight: Double = 0.90,
        val tokenWeight: Double = 0.75,
        val exactOnly: Boolean = false,
    )

    data class ParsedQuery(
        val normalizedPhrase: String,
        val allTokens: List<String>,
        val contentTokens: List<String>,
        val headTokens: List<String>,
        val tailTokens: List<String>,
        val hasPrepositionSplit: Boolean,
        val activeModifiers: Set<ContextModifierKind>,
    )

    private val NON_ALNUM_REGEX = Regex("[^\\p{L}\\p{Nd}]+")
    private val WHITESPACE_REGEX = Regex("\\s+")

    private val STOPWORDS = setOf(
        "di", "da", "del", "della", "dei", "delle", "dello", "degli", "dell",
        "al", "alla", "allo", "agli", "alle", "all",
        "dal", "dalla", "dallo", "dagli", "dalle", "dall",
        "nel", "nella", "nello", "nei", "nelle", "negli", "nell",
        "sul", "sulla", "sullo", "sui", "sulle", "sugli", "sull",
        "a", "ad", "il", "lo", "la", "i", "gli", "le", "l", "d",
        "un", "uno", "una", "e", "ed", "o", "od",
        "con", "per", "in", "su", "senza", "tipo", "stile", "gusto", "sapore", "uso",
    )

    private val PREPOSITION_SPLITTERS = setOf(
        "di", "da", "del", "della", "dei", "delle", "dello", "degli", "dell",
        "al", "alla", "allo", "agli", "alle", "all",
        "con", "per", "in", "nel", "nella", "senza", "gusto", "sapore", "tipo", "stile", "d",
    )

    private val VITAMIN_LETTERS = setOf("a", "b", "c", "d", "e", "k")

    val CORNETTI_BAKERY_CUES: Set<String> = setOf(
        "crema", "cioccolato", "nutella", "pistacchio", "marmellata", "miele",
        "integrale", "integrali", "sfoglia", "vuoti", "vuoto", "farciti", "farcito",
        "croissant", "brioche",
    )

    private val NEUTRAL_DIETARY_TOKENS = setOf(
        "bio", "biologico", "biologica", "biologici", "biologiche",
        "vegano", "vegana", "vegani", "vegane", "vegan",
        "integrale", "integrali", "delattosato", "delattosata",
        "artigianale", "artigianali", "classico", "classica",
    )

    private val NEUTRAL_DIETARY_PHRASES = listOf(
        "senza glutine",
        "gluten free",
        "senza lattosio",
        "senza zuccheri",
        "senza zucchero",
        "fatto in casa",
        "fatta in casa",
        "km 0",
        "alta qualita",
    )

    private val SIMILARITY_PREFIXES = listOf(
        "simile a ", "simile ai ", "simile agli ", "simile alle ", "simile al ", "simile allo ", "simile alla ",
        "simili a ", "simili ai ", "come i ", "come gli ", "come le ", "come il ", "come lo ", "come la ", "come ",
        "nel reparto ", "nella categoria ", "reparto ", "categoria ", "sotto ",
    )

    private val DANGLING_SYNONYM_PREPOSITIONS = listOf(
        " di", " da", " del", " della", " dei", " delle", " dello", " degli", " dell",
        " al", " alla", " allo", " agli", " alle", " all",
        " a", " ai", " ad", " in", " nel", " nella", " nello", " nei", " nelle", " negli", " nell",
        " su", " sul", " sulla", " sullo", " sui", " sulle", " sugli", " sull",
        " con", " per", " senza", " e", " o",
    )

    /**
     * Nomi testa "contenitore/taglio" che dipendono dal complemento successivo
     * (es. "filetto di platessa", "latte di mandorla", "farina di ceci").
     */
    val CARRIER_HEAD_NOUNS: Set<String> = setOf(
        "filetto", "filetti", "trancio", "tranci", "fettina", "fettine", "fetta", "fette",
        "carpaccio", "tartare", "macinato", "spezzatino", "straccetti", "bocconcini",
        "spiedini", "spiedino", "polpette", "polpetta", "hamburger", "burger",
        "salsiccia", "salsicce", "bevanda", "farina", "crema", "burro",
        "semi", "seme", "germogli", "fiocchi", "granella",
        "pate", "bastoncini", "anelli", "omogeneizzato", "omogeneizzati",
        "purea", "sciroppo", "infuso", "tisana", "liquore",
    )

    val FOOD_LEVEL1_NAMES: Set<String> = setOf(
        "Ortofrutta",
        "Pane, pizza e pasticceria",
        "Carne e salumi",
        "Pesce e frutti di mare",
        "Latte, uova e gastronomia",
        "Surgelati",
        "Dispensa",
        "Bevande",
    ).map { normalizeKey(it) }.toSet()

    val NON_FOOD_CLEANING_LEVEL1_NAMES: Set<String> = setOf(
        "Pulizia e consumabili casa",
    ).map { normalizeKey(it) }.toSet()

    val NON_FOOD_PERSONAL_LEVEL1_NAMES: Set<String> = setOf(
        "Igiene e cura della persona",
        "Salute e benessere",
    ).map { normalizeKey(it) }.toSet()

    val NON_FOOD_HOME_LEVEL1_NAMES: Set<String> = setOf(
        "Cucina e tavola",
        "Casa e arredamento",
        "Ferramenta, manutenzione e giardino",
        "Elettronica e ufficio",
        "Cartoleria, scuola e creatività",
        "Abbigliamento e accessori",
        "Sport, viaggi e mobilità",
        "Giochi, cultura, feste e regali",
    ).map { normalizeKey(it) }.toSet()

    val PET_LEVEL1_NAME: String = normalizeKey("Animali")
    val BABY_LEVEL1_NAME: String = normalizeKey("Infanzia")
    val FROZEN_LEVEL1_NAME: String = normalizeKey("Surgelati")
    val ORTOFRUTTA_LEVEL1_NAME: String = normalizeKey("Ortofrutta")
    val DISPENSA_LEVEL1_NAME: String = normalizeKey("Dispensa")
    val CONSERVE_LEVEL2_NAME: String = normalizeKey("Conserve e piatti pronti")

    fun normalizeKey(raw: String): String {
        val base = ProductNameNormalizer.normalize(raw)
        if (base.isEmpty()) return ""
        val withCompounds = base
            .replace("sott'olio", "sottolio")
            .replace("sott'oli", "sottoli")
            .replace("sott'aceto", "sottaceto")
            .replace("sott’olio", "sottolio")
            .replace("sott’oli", "sottoli")
            .replace("sott’aceto", "sottaceto")
        val cleaned = NON_ALNUM_REGEX.replace(withCompounds, " ")
        return WHITESPACE_REGEX.replace(cleaned, " ").trim()
    }

    fun isDanglingSynonym(term: String): Boolean {
        val folded = ProductNameNormalizer.normalize(term)
        return folded.endsWith("'") ||
            folded.endsWith("’") ||
            DANGLING_SYNONYM_PREPOSITIONS.any { folded.endsWith(it) }
    }

    fun stripHintPrefixes(rawHint: String): String {
        var current = normalizeKey(rawHint)
        var changed = true
        while (changed && current.isNotEmpty()) {
            changed = false
            for (prefix in SIMILARITY_PREFIXES) {
                if (current.startsWith(prefix)) {
                    current = current.removePrefix(prefix).trim()
                    changed = true
                }
            }
        }
        return current
    }

    fun parseQuery(raw: String, additionalModifierSource: String? = null): ParsedQuery {
        val normalizedBase = normalizeKey(raw)
        if (normalizedBase.isEmpty()) {
            return ParsedQuery(
                normalizedPhrase = "",
                allTokens = emptyList(),
                contentTokens = emptyList(),
                headTokens = emptyList(),
                tailTokens = emptyList(),
                hasPrepositionSplit = false,
                activeModifiers = emptySet(),
            )
        }

        val modSource = buildString {
            append(normalizedBase)
            if (!additionalModifierSource.isNullOrBlank()) {
                append(' ')
                append(normalizeKey(additionalModifierSource))
            }
        }

        val activeModifiers = detectContextModifiers(modSource)

        var strippedNeutral = normalizedBase
        for (phrase in NEUTRAL_DIETARY_PHRASES) {
            strippedNeutral = strippedNeutral.replace(" $phrase ", " ")
            if (strippedNeutral.startsWith("$phrase ")) {
                strippedNeutral = strippedNeutral.removePrefix("$phrase ").trim()
            }
            if (strippedNeutral.endsWith(" $phrase")) {
                strippedNeutral = strippedNeutral.removeSuffix(" $phrase").trim()
            }
            if (strippedNeutral == phrase) {
                strippedNeutral = ""
            }
        }

        val rawTokens = WHITESPACE_REGEX.split(strippedNeutral.trim()).filter { it.isNotEmpty() }
        // Keep "vegano/vegetale" if paired with dairy/meat substitute words
        val hasVeganFoodAnchor = rawTokens.any {
            it in setOf(
                "latte", "bevanda", "yogurt", "formaggio", "mozzarella", "ricotta",
                "burger", "polpette", "panna", "ragu",
                "cotoletta", "wurstel", "affettato", "besciamella", "maionese",
            )
        }
        val hasVitamina = rawTokens.any { it == "vitamina" || it == "vitamine" }
        val hasCornettiBakeryCue = rawTokens.any { it == "cornetto" || it == "cornetti" } &&
            rawTokens.any { it in CORNETTI_BAKERY_CUES }

        val prepIndex = (1 until rawTokens.lastIndex)
            .firstOrNull { rawTokens[it] in PREPOSITION_SPLITTERS }
            ?: -1

        fun filterContent(tokens: List<String>): List<String> = tokens.filter { token ->
            if (token in STOPWORDS) return@filter false
            if (token in NEUTRAL_DIETARY_TOKENS) {
                if (hasVeganFoodAnchor && token.startsWith("vegan")) return@filter true
                if (hasCornettiBakeryCue && (token == "integrale" || token == "integrali")) return@filter true
                return@filter false
            }
            token.length >= 2 ||
                token.all { it.isDigit() } ||
                (hasVitamina && token in VITAMIN_LETTERS)
        }

        val contentTokens = filterContent(rawTokens)
        val filteredHead = if (prepIndex in 1 until rawTokens.lastIndex) {
            filterContent(rawTokens.subList(0, prepIndex))
        } else {
            emptyList()
        }
        val filteredTail = if (prepIndex in 1 until rawTokens.lastIndex) {
            filterContent(rawTokens.subList(prepIndex + 1, rawTokens.size))
        } else {
            emptyList()
        }
        val hasSplit = filteredHead.isNotEmpty() && filteredTail.isNotEmpty()
        val headTokens = if (hasSplit) filteredHead else contentTokens
        val tailTokens = if (hasSplit) filteredTail else emptyList()

        return ParsedQuery(
            normalizedPhrase = normalizedBase,
            allTokens = rawTokens,
            contentTokens = contentTokens.ifEmpty { rawTokens.filter { it !in STOPWORDS } },
            headTokens = headTokens.ifEmpty { contentTokens },
            tailTokens = tailTokens,
            hasPrepositionSplit = hasSplit,
            activeModifiers = activeModifiers,
        )
    }

    fun detectContextModifiers(normalizedText: String): Set<ContextModifierKind> {
        if (normalizedText.isEmpty()) return emptySet()
        val tokens = WHITESPACE_REGEX.split(normalizedText).filter { it.isNotEmpty() }
        val result = mutableSetOf<ContextModifierKind>()

        val hasFrozen = tokens.any {
            it.startsWith("surgelat") ||
                it.startsWith("congelat") ||
                it == "freezer" ||
                (it.startsWith("gelat") && !it.startsWith("gelatin"))
        }
        if (hasFrozen) result += ContextModifierKind.FROZEN

        val hasFresh = tokens.any {
            it.startsWith("fresc") || it.startsWith("sfus") || it == "orto"
        } || normalizedText.contains("dal fruttivendolo")
        if (hasFresh) result += ContextModifierKind.FRESH

        val hasRabbitPetCue = tokens.any {
            it in setOf("pellet", "fieno", "mangime", "gabbia", "lettiera", "animali", "roditori", "snack", "ciotola", "beverino")
        }
        val hasPet = tokens.any {
            it in setOf(
                "cane", "cani", "gatto", "gatti", "animali", "canarini",
                "uccelli", "roditori", "croccantini", "lettiera",
                "lettiere", "sabbietta", "guinzaglio", "collare", "tiragraffi",
                "mangime", "antipulci", "pettorina", "acquario",
            ) || (it == "conigli" && hasRabbitPetCue)
        }
        if (hasPet) result += ContextModifierKind.PET

        val hasBaby = tokens.any {
            it in setOf("bimbo", "bimbi", "neonato", "neonati", "infanzia", "biberon", "ciuccio", "ciucci", "plasmon", "fissan") ||
                it.startsWith("pannolin") ||
                it.startsWith("omogeneizzat")
        }
        if (hasBaby) result += ContextModifierKind.BABY

        val hasHomeStorageBox = normalizedText.contains("portaoggetti") || normalizedText.contains("scatole")
        val hasBeverageCan = tokens.any {
            it in setOf("cola", "birra", "aranciata", "limonata", "chinotto", "soda", "energy", "te", "succo", "tonica", "bibita", "vino", "spritz")
        }
        val hasBottleBeverageOrDairy = tokens.any {
            it in setOf("latte", "yogurt", "kefir", "succo", "acqua", "vino", "olio", "birra", "spremuta")
        }
        val hasCanned = !hasHomeStorageBox && !hasBeverageCan && (
            normalizedText.contains("in scatola") ||
                normalizedText.contains("in lattina") ||
                normalizedText.contains("in barattolo") ||
                (!hasBottleBeverageOrDairy && normalizedText.contains("in vetro")) ||
                normalizedText.contains("in salamoia") ||
                normalizedText.contains("al naturale") ||
                tokens.any {
                    it.startsWith("conservat") ||
                        it.startsWith("sottoli") ||
                        it.startsWith("sottacet") ||
                        it.startsWith("sciroppat")
                }
            )
        if (hasCanned) result += ContextModifierKind.CANNED_OR_JARRED

        val hasSkinOrHairDry = tokens.any { it in setOf("pelle", "capelli", "viso", "mani", "shampoo") }
        val hasPasta = tokens.any { it == "pasta" }
        val hasDried = !hasSkinOrHairDry && !hasPasta && !hasPet &&
            !normalizedText.contains("frutta secca") &&
            tokens.any {
                (it.startsWith("secc") && it != "secchio" && !it.startsWith("secchiell")) ||
                    it.startsWith("essiccat") ||
                    it.startsWith("disidratat")
            }
        if (hasDried) result += ContextModifierKind.DRIED

        val hasFattoInCasa = normalizedText.contains("fatt in casa") ||
            normalizedText.contains("fatto in casa") ||
            normalizedText.contains("fatta in casa")
        val hasPiattiPronti = normalizedText.contains("piatti pronti")
        val hasDisposablesPiatti = !hasPiattiPronti && tokens.contains("piatti") && tokens.any {
            it in setOf("detersivo", "detersivi", "detergente", "lavastoviglie", "spugna", "spugne", "plastica", "carta", "monouso", "brillantante", "mano")
        }
        val hasPersonalCleanserCue = tokens.any {
            it.startsWith("intim") ||
                it in setOf("viso", "corpo", "mani", "capelli", "capello", "latte", "bimbo", "bimbi", "neonato", "neonati", "pelle", "occhi", "labbra", "piedi")
        }
        val hasCleaning = hasDisposablesPiatti ||
            normalizedText.contains("carta igienica") ||
            tokens.any {
                it.startsWith("detersiv") ||
                    (it.startsWith("detergent") && !hasPersonalCleanserCue) ||
                    it.startsWith("puliz") ||
                    it.startsWith("sgrassat") ||
                    it.startsWith("candeggin") ||
                    it.startsWith("anticalcar") ||
                    it.startsWith("ammorbident") ||
                    it.startsWith("smacchiat") ||
                    it.startsWith("lavastovigl") ||
                    it in setOf(
                        "bucato", "lavatrice", "lavapavimenti", "spugna", "spugne",
                        "mocio", "scopa", "varechina", "varecchina", "vetril",
                        "scottex", "disgorgante", "sturalavandini",
                        "antitarme", "insetticida", "amuchina",
                    )
            } || (tokens.contains("casa") && !hasFattoInCasa && tokens.any {
            it in setOf("pulizia", "pulire", "detergente", "profumo", "spray", "cura", "consumabili", "arredamento")
        }) || (tokens.contains("bagno") && tokens.any {
            it in setOf("detergente", "spray", "wc", "accessori", "tappetino", "dispenser", "portasapone", "schiuma")
        })
        if (hasCleaning) result += ContextModifierKind.NON_FOOD_CLEANING

        val hasCosmeticAnchor = tokens.any {
            it in setOf("crema", "creme", "olio", "oli", "burro", "latte", "lozione", "siero", "maschera", "gel", "scrub", "esfoliante", "tonico") ||
                it.startsWith("detergent")
        }
        val hasBodyHairTarget = tokens.any {
            it.startsWith("intim") ||
                it in setOf("corpo", "viso", "capelli", "capello", "pelle", "labbra", "piedi", "unghie", "barba", "occhi") ||
                (it == "mani" && !tokens.contains("piatti"))
        }
        val hasPersonalCare = (hasCosmeticAnchor && hasBodyHairTarget) || tokens.any {
            it.startsWith("dentifric") ||
                it.startsWith("spazzolin") ||
                it.startsWith("collutor") ||
                it.startsWith("bagnoschium") ||
                it.startsWith("docciaschium") ||
                it.startsWith("deodorant") ||
                it.startsWith("struccant") ||
                (it.startsWith("detergent") && hasPersonalCleanserCue) ||
                it in setOf(
                    "shampoo", "balsamo", "sapone", "saponetta", "rasoio", "rasoi",
                    "lamette", "dopobarba", "assorbenti", "salvaslip", "tamponi",
                    "profumo", "mascara", "rossetto", "fondotinta", "micellare",
                    "solare", "doposole", "burrocacao", "tachipirina", "paracetamolo",
                    "ibuprofene", "aspirina", "cerotti", "garze", "integratore",
                    "vitamina", "fazzolettini",
                )
        }
        if (hasPersonalCare) result += ContextModifierKind.NON_FOOD_PERSONAL

        val hasTablewarePiatti = !hasPiattiPronti && tokens.contains("piatti") && tokens.any {
            it in setOf("piani", "fondi", "ceramica", "porcellana", "vetro", "servizio")
        }
        val hasStationeryCue = tokens.any {
            it in setOf(
                "blu", "nere", "nera", "rosse", "rossa", "verdi", "verde",
                "biro", "sfera", "stilografica", "gel", "cancellabili", "cancellabile",
                "colorate", "colorati", "evidenziatore", "evidenziatori",
                "matita", "matite", "quaderno", "quaderni", "ufficio", "scuola",
                "cartoleria", "bic", "pilot", "inchiostro",
            )
        }
        val hasCoffeeFoodCue = tokens.any {
            it in setOf("caffe", "miscela", "macinato", "grani", "decaffeinato", "arabica", "orzo", "cialde", "capsule")
        }
        val hasBreadCue = tokens.any {
            it in setOf("pane", "farina", "integrale", "integrali", "cereali", "segale", "olive", "forno", "caserecce", "casereccio", "pagnotta", "filone")
        }
        val hasNonFoodHome = hasTablewarePiatti ||
            ("penne" in tokens && hasStationeryCue) ||
            ("moka" in tokens && !hasCoffeeFoodCue) ||
            ("ciabatte" in tokens && !hasBreadCue) ||
            tokens.any {
                it.startsWith("lampadin") ||
                    it.startsWith("batteri") ||
                    it in setOf(
                        "padella", "pentola", "casseruola", "tagliere", "scolapasta",
                        "posate", "bicchieri", "calici", "tazza", "caffettiera",
                        "thermos", "borraccia", "candela", "candele", "terriccio",
                        "concime", "trapano", "cacciavite", "pinza", "silicone",
                        "quaderno", "quaderni", "penna", "matita", "matite",
                        "righello", "forbici", "caricabatterie", "cuffie", "pile",
                        "calzini", "scarpe", "giocattoli", "puzzle",
                        "libro", "libri", "palloncini",
                    )
            }
        if (hasNonFoodHome) result += ContextModifierKind.NON_FOOD_HOME

        return result
    }

    private val NO_CE_TO_CIA = setOf("pesce", "noce", "luce", "voce", "croce", "fauce", "merce")
    private val NO_GE_TO_GIA = setOf("legge", "gregge")

    /**
     * Forme flessive bidirezionali (singolare/plurale) per un token, senza
     * collassare diminutivi come "fagiolini" su "fagioli".
     */
    fun inflectionKeys(token: String): Set<String> {
        if (token.length < 4) return setOf(token)
        val keys = linkedSetOf(token)
        when {
            token.length >= 5 && token.endsWith("che") -> keys += token.dropLast(3) + "ca"
            token.length >= 5 && token.endsWith("ghe") -> keys += token.dropLast(3) + "ga"
            token.length >= 5 && token.endsWith("chi") -> {
                keys += token.dropLast(3) + "co"
                keys += token.dropLast(3) + "chio"
            }
            token.length >= 5 && token.endsWith("ghi") -> {
                keys += token.dropLast(3) + "go"
                keys += token.dropLast(3) + "ghio"
            }
            token.length >= 5 && token.endsWith("cie") -> keys += token.dropLast(1) + "a"
            token.length >= 5 && token.endsWith("gie") -> keys += token.dropLast(1) + "a"
            token.length >= 5 && token.endsWith("ce") && token !in NO_CE_TO_CIA -> keys += token.dropLast(1) + "ia"
            token.length >= 5 && token.endsWith("ge") && token !in NO_GE_TO_GIA -> keys += token.dropLast(1) + "ia"
            token.endsWith("i") -> {
                val base = token.dropLast(1)
                keys += base + "o"
                keys += base + "e"
                keys += base + "io"
            }
            token.endsWith("e") -> {
                if (token !in NO_CE_TO_CIA && token !in NO_GE_TO_GIA) {
                    keys += token.dropLast(1) + "a"
                }
                keys += token.dropLast(1) + "i"
            }
            token.length >= 5 && token.endsWith("ca") -> keys += token.dropLast(2) + "che"
            token.length >= 5 && token.endsWith("ga") -> keys += token.dropLast(2) + "ghe"
            token.length >= 5 && (token.endsWith("cia") || token.endsWith("gia")) -> {
                keys += token.dropLast(2) + "e"
                keys += token.dropLast(1) + "e"
            }
            token.endsWith("a") -> {
                keys += token.dropLast(1) + "e"
            }
            token.length >= 5 && token.endsWith("co") -> {
                keys += token.dropLast(2) + "chi"
                keys += token.dropLast(1) + "i"
            }
            token.length >= 5 && token.endsWith("go") -> {
                keys += token.dropLast(2) + "ghi"
                keys += token.dropLast(1) + "i"
            }
            token.length >= 5 && token.endsWith("io") -> {
                keys += token.dropLast(2) + "i"
                keys += token.dropLast(1) + "i"
            }
            token.endsWith("o") -> {
                keys += token.dropLast(1) + "i"
            }
        }
        return keys
    }

    private val DIMINUTIVE_SUFFIXES = listOf(
        "olini", "olino", "oline", "olina",
        "ellini", "ellino", "elline", "ellina",
        "etti", "etto", "ette", "etta",
        "otti", "otto", "otte", "otta",
        "ucci", "uccio", "ucce", "uccia",
        "ini", "ino", "ine", "ina",
        "oni", "one", "ona",
    )

    /**
     * Radice alterata/diminutiva opzionale per fallback secondario (mai prioritaria sul lessico esatto).
     */
    fun diminutiveStem(token: String): String? {
        if (token.length < 8) return null
        for (suffix in DIMINUTIVE_SUFFIXES) {
            if (token.endsWith(suffix) && token.length - suffix.length >= 5) {
                return token.dropLast(suffix.length)
            }
        }
        return null
    }

    /**
     * Voci del lessico semantico curato, mappate ai nomi esatti dei 455 L3 di `catalog.db`.
     */
    val entries: List<LexiconEntry> = listOf(
        // === ORTOFRUTTA ===
        entry("Mele e pere", "mela", "mele", "pera", "pere", "nashi", "mela annurca", "mela pink lady", "mela granny smith", "mela stark", "pera kaiser", "pera conference", "pera decana", "pera coscia"),
        entry("Agrumi", "arancia", "arance", "arancia rossa", "tarocco", "limone", "limoni", "mandarino", "mandarini", "mandarina", "clementina", "clementine", "mandarancio", "pompelmo", "pompelmo rosa", "lime", "cedro", "bergamotto", "mapo", "kumquat"),
        entry("Frutta a nocciolo", "pesca", "pesche", "pesca noce", "nettarina", "nettarine", "percoca", "percoche", "albicocca", "albicocche", "prugna", "prugne", "susina", "susine", "ciliegia", "ciliegie", "amarena", "amarene", "visciola"),
        entry("Uva e fichi", "uva", "uva bianca", "uva nera", "uva rosata", "uva fragola", "uva pizzutella", "fico", "fichi"),
        entry("Frutti di bosco", "fragola", "fragole", "fragoline", "fragoline di bosco", "mirtillo", "mirtilli", "lampone", "lamponi", "mora", "more", "ribes", "ribes rosso", "ribes nero", "uva spina", "cranberry"),
        entry("Meloni e angurie", "anguria", "angurie", "cocomero", "melone", "meloni", "melone retato", "melone cantalupo", "melone giallo"),
        entry("Frutta tropicale ed esotica", "banana", "banane", "ananas", "mango", "avocado", "papaya", "cocco", "noce di cocco", "passion fruit", "frutto della passione", "maracuja", "litchi", "lychee", "pitaya", "dragon fruit", "guaiava", "guava", "carambola", "platano", "mangostano", "rambutan"),
        entry("Altra frutta fresca", "kiwi", "melagrana", "melograno", "castagna", "castagne", "marroni", "cachi", "kaki", "loto", "loti", "nespola", "nespole", "fico d india", "fichi d india", "giuggiole", "mela cotogna", "cotogna", "cotogne", "corbezzoli", "rabarbaro"),

        entry("Insalate e ortaggi a foglia", "lattuga", "insalata", "rucola", "cicoria", "iceberg", "spinaci", "spinacio", "spinacino", "valeriana", "songino", "radicchio", "scarola", "indivia", "biete", "bietola", "bietole", "coste", "friarielli", "cime di rapa", "broccoletti", "catalogna", "puntarelle", "lattughino", "gentilina", "agretti", "barba di frate", "cavolo riccio", "kale", "pak choi", "erbette"),
        entry("Cavoli e crucifere", "broccoli", "broccolo", "cavolfiore", "cavolo", "cavolo nero", "cavolo cappuccio", "cavolo verza", "verza", "cavoletti di bruxelles", "cavolini di bruxelles", "cavolo rosso", "broccolo romanesco", "romanesco", "cavolo rapa"),
        entry("Pomodori", "pomodoro", "pomodori", "pomodorini", "datterini", "ciliegini", "pachino", "piccadilly", "cuore di bue", "san marzano", "ramato", "costoluto", "camone"),
        entry("Peperoni, melanzane e zucchine", "zucchina", "zucchine", "zucchino", "melanzana", "melanzane", "peperone", "peperoni", "peperoncino", "peperoncini", "friggitelli", "peperoni friggitelli", "fiori di zucca", "fiori di zucchina"),
        entry("Cetrioli e zucche", "cetriolo", "cetrioli", "zucca", "zucche", "zucca delica", "zucca violina", "zucca mantovana"),
        entry("Finocchi, carciofi e ortaggi a fusto", "finocchio", "finocchi", "sedano", "sedano rapa", "carciofo", "carciofi", "asparago", "asparagi", "cardo", "cardi"),
        entry("Patate e altri tuberi", "patata", "patate", "patata dolce", "patate dolci", "batata", "topinambur"),
        entry("Carote, barbabietole e altre radici", "carota", "carote", "carotine", "rapa", "rape", "barbabietola", "barbabietole", "rapa rossa", "ravanello", "ravanelli", "daikon", "pastinaca", "rafano", "cren", "zenzero fresco", "radice di zenzero"),
        entry("Cipolle, aglio e porri", "cipolla", "cipolle", "cipollotto", "cipollotti", "scalogno", "aglio", "porro", "porri"),
        entry("Legumi freschi", "fagiolini", "fagiolino", "fagiolo verde", "fagiolini verdi", "piattoni", "taccole", "taccola", "fave fresche", "fave", "piselli freschi", "piselli", "pisellini", "edamame"),
        entry("Legumi freschi", "cornetti", exactWeight = 0.97, tokenWeight = 0.75, exactOnly = true),
        entry("Altri ortaggi freschi", "pannocchia", "pannocchie", "mais dolce fresco", "okra", "baccelli"),
        entry("Funghi freschi", "funghi", "fungo", "champignon", "porcini", "funghi porcini", "finferli", "gallinacci", "chiodini", "pleurotus", "orecchioni", "cardoncelli", "shiitake", "tartufo"),
        entry("Erbe aromatiche fresche", "basilico", "prezzemolo", "rosmarino", "salvia", "menta", "timo", "origano", "erba cipollina", "coriandolo", "aneto", "maggiorana", "alloro", "dragoncello"),
        entry("Germogli e microverdure", "germogli", "germogli di soia", "germogli di bambu", "crescione", "microverdure"),
        entry("Insalate lavate e mix", "insalata mista", "misticanza", "insalata in busta", "rucola in busta", "valeriana in busta"),
        entry("Verdure tagliate e mix da cuocere", "misto soffritto", "soffritto", "minestrone fresco", "mix per wok", "verdure tagliate"),
        entry("Frutta tagliata e macedonie fresche", "macedonia", "macedonia fresca", "frutta tagliata"),

        // === PANE, PIZZA E PASTICCERIA ===
        entry("Pane in pagnotta e filoni", "pane", "pagnotta", "filone", "baguette", "ciabatta", "ciabatte di pane", "ciabatte ai cereali", "ciabatte alle olive", "pane casereccio", "pane toscano", "pane pugliese", "pane di altamura", "pane cafone", "pane integrale", "pane ai cereali", "pane di segale", "pane ai semi", "sfilatino"),
        entry("Panini e rosette", "panino", "panini", "rosetta", "rosette", "michetta", "michette", "ciabattina", "ciabattine", "tartaruga", "mantovana", "panino al latte", "burger bun", "panini da hamburger", "panini per hot dog"),
        entry("Pane a fette e da toast", "pan carre", "pancarre", "pane in cassetta", "pane da toast", "pane per tramezzini", "bauletto", "pane a fette"),
        entry("Piadine, tortillas e pani piatti", "piadina", "piadine", "tortilla", "tortillas", "wrap", "pita", "pane pita", "naan", "pane naan", "pane carasau", "carasau", "guttiau", "pane azzimo", "tigelle", "crescentine"),
        entry("Pizza e basi precotte", "pizza", "base per pizza", "pizza margherita", "pinsa", "pinsa romana", "base pinsa", "pizzette"),
        entry("Focacce e schiacciate", "focaccia", "focacce", "schiacciata", "schiacciate", "focaccia genovese", "focaccia barese", "focaccia rossa", "focaccia alle olive", "sfincione", "farinata"),
        entry("Grissini, taralli e prodotti secchi da forno", "grissini", "taralli", "tarallini", "crostini", "bruschette", "friselle", "freselle", "schiacciatine"),
        entry("Rustici e sfoglie salate", "panzerotto", "panzerotti", "rustico", "rustici", "calzone", "calzoni", "torta salata", "quiche", "sfogliatine salate", "erbazzone"),
        entry("Cornetti e brioche", "cornetto", "brioche", "croissant", "treccia", "pain au chocolat", "fagottino", "maritozzo", "saccottino", "cornetti alla crema", "cornetti al cioccolato", "cornetti alla nutella", "cornetti al pistacchio", "cornetti alla marmellata", "cornetti al miele", "cornetti integrali", "cornetti sfoglia", "cornetti farciti", "cornetti vuoti"),
        entry("Torte e crostate", "torta", "crostata", "crostatina", "torta di mele", "torta di mela", "torta al cioccolato", "torta margherita", "cheesecake", "strudel"),
        entry("Pasticceria fresca e mignon", "pasticcini", "mignon", "cannolo", "cannoli", "bigne", "bombolone", "bomboloni", "krapfen", "eclair", "profiteroles", "sfogliatella", "baba", "macaron"),
        entry("Dolci da forno e da ricorrenza", "panettone", "pandoro", "colomba", "muffin", "plumcake", "ciambella", "ciambellone", "pan di spagna", "sfogliatine"),
        entry("Merendine confezionate", "merendine", "merenda", "flauti", "fiesta", "buondi", "pangoccioli", "camille", "nastrine"),

        // === CARNE E SALUMI ===
        entry("Tagli di manzo", "manzo", "bistecca", "costata", "fiorentina", "filetto di manzo", "tagliata", "carpaccio", "roastbeef", "spezzatino", "bollito", "scamone", "sottofiletto", "controfiletto", "entrecote", "straccetti di manzo"),
        entry("Tagli di vitello", "vitello", "fettine di vitello", "ossobuco", "osso buco", "scaloppine", "nodini di vitello", "vitellone"),
        entry("Frattaglie bovine", "fegato bovino", "trippa", "coratella", "lingua bovina"),
        entry("Tagli di maiale", "maiale", "suino", "lonza", "lombo", "arista", "braciola", "braciole", "costine", "puntine", "filetto di maiale", "stinco"),
        entry("Frattaglie suine", "fegato di maiale", "fegatelli"),
        entry("Pollo", "pollo", "petto di pollo", "fesa di pollo", "cosce di pollo", "fusi di pollo", "sovracosce", "ali di pollo", "alette di pollo", "pollo arrosto", "bocconcini di pollo", "straccetti di pollo"),
        entry("Tacchino", "tacchino", "petto di tacchino", "fesa di tacchino", "coscia di tacchino", "fettine di tacchino"),
        entry("Anatra, oca e altro pollame", "anatra", "oca", "faraona", "quaglia", "quaglie", "cappone", "galletto"),
        entry("Coniglio", "coniglio"),
        entry("Agnello e ovino", "agnello", "costolette di agnello", "abbacchio", "arrosticini", "pecora", "cosciotto di agnello"),
        entry("Capretto e caprino", "capretto"),
        entry("Selvaggina", "cinghiale", "cervo", "capriolo", "lepre", "fagiano"),
        entry("Equino e altre carni", "cavallo", "fettine di cavallo", "carne equina", "struzzo"),
        entry("Carne macinata", "macinato", "carne macinata", "tritato", "macinato di manzo", "macinato misto", "tartare"),
        entry("Hamburger e polpette", "hamburger", "polpette", "polpettine", "polpettone", "svizzere", "svizzera", "burger di pollo", "burger di manzo", "burger di tacchino"),
        entry("Salsicce fresche", "salsiccia", "salsicce", "luganiga", "luganega", "salamella", "salamelle", "verzini"),
        entry("Spiedini e involtini", "spiedini", "involtini", "involtino"),
        entry("Carni marinate e impanate", "cotoletta", "cotolette", "cordon bleu", "alette marinate", "pollo impanato", "fettine impanate", "costine marinate", "kebab"),
        entry("Prosciutti crudi e cotti", "prosciutto", "prosciutto crudo", "prosciutto cotto", "prosciutto di parma", "san daniele", "culatello", "spalla cotta"),
        entry("Salami e insaccati stagionati", "salame", "salame milano", "salame felino", "salame ungherese", "salame piccante", "soppressata", "finocchiona", "coppa", "capocollo", "nduja", "ciauscolo", "cacciatorini", "strolghino"),
        entry("Bresaola, speck e altri salumi stagionati", "bresaola", "speck", "carne salada", "mocetta"),
        entry("Mortadella, würstel e carni cotte", "mortadella", "wurstel", "porchetta", "fesa di tacchino arrosto", "arrosto di tacchino"),
        entry("Pancetta, guanciale e lardo lavorati", "pancetta", "guanciale", "lardo", "bacon"),
        entry("Cotechino e zampone", "cotechino", "zampone"),
        entry("Carni in scatola e paté", "carne in scatola", "simmenthal", "manzotin", "pate", "pate di fegato", "carne in gelatina"),

        // === PESCE E FRUTTI DI MARE ===
        entry("Pesce azzurro", "alici", "acciughe", "sarde", "sardine", "sgombro", "sgombri", "palamita", "aguglia"),
        entry("Tonno e pesce spada", "tonno", "tonno fresco", "trancio di tonno", "pesce spada", "ricciola"),
        entry("Salmone e trota", "salmone", "salmone fresco", "filetto di salmone", "trancio di salmone", "trota", "trota salmonata", "salmerino"),
        entry("Merluzzo e nasello", "merluzzo", "nasello", "filetto di merluzzo", "cuori di merluzzo"),
        entry("Orata, branzino e altri pesci", "pesce", "pesci", "orata", "branzino", "spigola", "sogliola", "platessa", "rombo", "cernia", "dentice", "sarago", "triglia", "triglie", "pescatrice", "rana pescatrice", "coda di rospo", "pesce persico", "pangasio", "tilapia", "halibut", "cefalo", "anguilla"),
        entry("Cozze, vongole e altri bivalvi", "cozze", "vongole", "telline", "fasolari", "capesante", "ostriche", "cannolicchi"),
        entry("Polpo, seppie e calamari", "polpo", "polipo", "seppie", "seppia", "calamari", "calamaro", "totani", "totano", "moscardini"),
        entry("Gamberi e mazzancolle", "gamberi", "gamberetti", "mazzancolle", "gamberoni", "gambero rosso", "canocchie"),
        entry("Scampi, granchi e astici", "scampi", "scampo", "astice", "astici", "aragosta", "granchio", "granchi"),
        entry("Pesce in scatola o in vaso", "tonno in scatola", "tonno in olio", "tonno al naturale", "sgombro in scatola", "filetti di alici", "acciughe sottolio", "sardine in scatola"),
        entry("Pesce affumicato e marinato", "salmone affumicato", "trota affumicata", "pesce spada affumicato", "alici marinate", "aringa", "aringhe"),
        entry("Pesce salato ed essiccato", "baccala", "stoccafisso", "bottarga", "acciughe sotto sale"),
        entry("Uova di pesce", "caviale", "uova di lompo", "uova di salmone"),
        entry("Surimi e preparati ittici freschi", "surimi", "polpa di granchio", "bastoncini di surimi"),

        // === LATTE, UOVA E GASTRONOMIA ===
        entry("Latte fresco", "latte", "latte fresco", "latte intero", "latte scremato", "latte parzialmente scremato", "latte di capra"),
        entry("Latte UHT", "latte uht", "latte a lunga conservazione"),
        entry("Latte in polvere e condensato", "latte condensato", "latte in polvere", "latte evaporato"),
        entry("Yogurt e skyr", "yogurt", "yogurt greco", "skyr", "yogurt bianco", "yogurt magro", "yogurt intero"),
        entry("Kefir e latte fermentato", "kefir", "kefir di latte", "ayran", "latticello"),
        entry("Budini e dessert refrigerati", "budino", "panna cotta", "creme caramel", "mousse", "tiramisu", "crema catalana"),
        entry("Mozzarella, burrata e fiordilatte", "mozzarella", "mozzarella di bufala", "fiordilatte", "burrata", "burratina", "stracciatella", "bocconcini di mozzarella", "ciliegine di mozzarella", "treccia di mozzarella", "nodini"),
        entry("Ricotta e altri formaggi freschi", "ricotta", "primo sale", "primosale", "robiola fresca", "crescenza", "squacquerone", "caprino", "casatella", "giuncata", "feta", "halloumi", "paneer", "quark", "fiocchi di latte", "caciotta fresca", "tomino fresco"),
        entry("Formaggi spalmabili e mascarpone", "mascarpone", "philadelphia", "formaggio spalmabile", "spalmabile", "formaggio cremoso"),
        entry("Formaggi a pasta molle ed erborinati", "gorgonzola", "brie", "camembert", "taleggio", "robiola", "stracchino", "roquefort", "quartirolo", "tomino"),
        entry("Formaggi a pasta filata e semidura", "scamorza", "provola", "provolone", "caciocavallo", "asiago", "fontina", "emmental", "emmenthal", "edamer", "edam", "gouda", "cheddar", "caciotta", "montasio", "toma", "sottilette", "formaggini", "galbanino"),
        entry("Formaggi stagionati e da grattugia", "parmigiano", "parmigiano reggiano", "grana", "grana padano", "pecorino", "pecorino romano", "pecorino sardo", "formaggio grattugiato"),
        entry("Burro e burro chiarificato", "burro", "burro chiarificato", "ghee", "burro salato"),
        entry("Panna da cucina e da montare", "panna", "panna da cucina", "panna fresca", "panna da montare", "panna spray"),
        entry("Creme vegetali da cucina e margarina", "margarina", "panna vegetale", "panna di soia", "besciamella vegetale", "besciamella vegana"),
        entry("Alternative vegetali a yogurt e formaggi", "yogurt di soia", "yogurt vegetale", "yogurt di cocco", "formaggio vegano", "formaggio vegetale", "mozzarella vegana", "ricotta di soia"),
        entry("Uova in guscio", "uova", "uovo", "uova fresche", "uova di quaglia"),
        entry("Albumi, tuorli e uova liquide", "albume", "albumi", "tuorlo", "tuorli"),
        entry("Pasta fresca non ripiena", "pasta fresca", "tagliatelle fresche", "tagliolini", "fettuccine fresche", "pappardelle", "trofie", "orecchiette fresche", "sfoglia per lasagne", "tonnarelli", "strozzapreti", "pici"),
        entry("Pasta fresca ripiena", "ravioli", "tortellini", "tortelloni", "agnolotti", "cappelletti", "pansoti", "culurgiones", "mezzelune", "canederli"),
        entry("Gnocchi freschi", "gnocchi", "gnocchetti", "chicche"),
        entry("Impasti freschi per pizza e dolci", "pasta sfoglia", "pasta brise", "pasta brisee", "pasta frolla", "pasta fillo", "impasto pizza", "base pizza fresca", "frolla"),
        entry("Primi e zuppe refrigerate", "zuppa fresca", "vellutata fresca", "passato di verdure fresco", "minestrone fresco"),
        entry("Secondi pronti refrigerati", "brasato", "roastbeef", "vitello tonnato", "parmigiana", "melanzane alla parmigiana"),
        entry("Contorni cotti e insalate composte", "insalata russa", "insalata capricciosa", "caponata"),
        entry("Panini, tramezzini e snack freschi", "tramezzino", "tramezzini", "sandwich", "poke", "sushi fresco"),
        entry("Spalmabili freschi, hummus e guacamole", "hummus", "guacamole", "tzatziki", "salsa tzatziki", "baba ganoush", "babaganoush", "crema di ceci"),
        entry("Tofu, tempeh e seitan", "tofu", "tempeh", "seitan"),
        entry("Burger vegetali e sostituti della carne refrigerati", "burger vegetale", "burger vegano", "polpette vegetali", "polpette vegane", "cotoletta vegetale", "cotoletta vegana", "wurstel vegetali", "wurstel vegani", "affettato vegetale", "affettato vegano"),

        // === SURGELATI ===
        entry("Verdure e legumi", "spinaci surgelati", "fagiolini surgelati", "piselli surgelati", "broccoli surgelati", "cavolfiore surgelato", "verdure miste surgelate", "edamame surgelati"),
        entry("Patate e contorni", "patatine surgelate", "patate surgelate", "polenta surgelata", "crocchette di patate surgelate"),
        entry("Frutta e frutti di bosco", "frutti di bosco surgelati", "fragole surgelate", "mango surgelato"),
        entry("Tagli di carne e pollame", "petto di pollo surgelato"),
        entry("Hamburger e preparati di carne", "hamburger surgelato", "cotolette surgelate", "nuggets surgelati", "polpette surgelate"),
        entry("Filetti e pesce intero", "bastoncini di pesce", "filetti di pesce surgelati", "merluzzo surgelato", "platessa surgelata", "salmone surgelato"),
        entry("Molluschi, crostacei e preparati ittici", "gamberi surgelati", "gamberetti surgelati", "calamari surgelati", "cozze surgelate", "vongole surgelate", "polpo surgelato", "anelli di calamaro"),
        entry("Pizze e focacce", "pizza surgelata", "focaccia surgelata"),
        entry("Primi e pasta ripiena", "lasagne surgelate", "tortellini surgelati", "ravioli surgelati"),
        entry("Zuppe e piatti unici", "minestrone surgelato", "zuppa surgelata", "paella surgelata"),
        entry("Snack e fritti", "suppli", "arancini", "olive ascolane", "anelli di cipolla", "chele di granchio"),
        entry("Pane, impasti e prodotti da colazione", "cornetto surgelato", "cornetti surgelati", "brioche surgelate"),
        entry("Gelati e semifreddi", "gelato", "gelati", "vaschetta gelato", "cornetto gelato", "stecco gelato", "torta gelato", "semifreddo", "gelato alla stracciatella"),
        entry("Sorbetti e ghiaccioli", "sorbetto", "ghiacciolo", "ghiaccioli", "granita"),
        entry("Ghiaccio alimentare", "ghiaccio", "cubetti di ghiaccio", "ghiaccio alimentare"),

        // === DISPENSA ===
        entry("Pasta secca", "pasta", "spaghetti", "penne", "fusilli", "rigatoni", "farfalle", "orecchiette", "mezze maniche", "paccheri", "bucatini", "linguine", "lasagne", "maccheroni", "ditalini", "pastina", "tortiglioni", "caserecce", "conchiglioni"),
        entry("Riso", "riso", "riso arborio", "riso carnaroli", "riso basmati", "riso jasmine", "riso venere", "riso rosso", "riso integrale", "riso parboiled", "risotto"),
        entry("Cereali in chicchi", "farro", "orzo", "orzo perlato", "quinoa", "grano saraceno", "miglio", "amaranto", "kamut", "spelta"),
        entry("Couscous e bulgur", "couscous", "cous cous", "bulgur", "fregola"),
        entry("Polenta e semole pronte", "polenta", "semolino", "taragna"),
        entry("Noodles e altri formati secchi", "noodles", "ramen", "udon", "soba", "spaghetti di soia", "spaghetti di riso"),
        entry("Farine di cereali", "farina", "farina 00", "farina 0", "farina manitoba", "farina integrale", "semola", "semola rimacinata", "farina di mais", "farina di riso", "farina di segale", "pangrattato"),
        entry("Farine di legumi e alternative", "farina di ceci", "farina di mandorle", "farina di cocco", "farina di castagne", "farina di piselli", "farina di pistacchio", "farina di nocciole", "farina di soia"),
        entry("Amidi e fecole", "amido di mais", "maizena", "fecola", "fecola di patate", "tapioca", "frumina"),
        entry("Lieviti e agenti lievitanti", "lievito", "lievito di birra", "lievito secco", "lievito per dolci", "lievito istantaneo", "cremor tartaro", "bicarbonato per dolci"),
        entry("Preparati per pane, pizza e dolci", "preparato per torte", "preparato per pancake", "preparato per pizza", "preparato per pane"),
        entry("Ingredienti e decorazioni per pasticceria", "vaniglia", "vanillina", "gelatina in fogli", "colla di pesce", "gocce di cioccolato", "granella di zucchero", "pasta di zucchero"),
        entry("Legumi secchi", "fagioli secchi", "fagioli cannellini", "ceci secchi", "lenticchie", "lenticchie secche", "cicerchie", "fave secche", "piselli spezzati", "azuki"),
        entry("Frutta a guscio", "noci", "noce", "nocciole", "nocciola", "mandorle", "mandorla", "pistacchi", "pistacchio", "pinoli", "pinolo", "anacardi", "anacardo", "arachidi", "noccioline", "noci pecan", "noci macadamia", "frutta secca"),
        entry("Frutta essiccata e disidratata", "uvetta", "uva passa", "datteri", "prugne secche", "albicocche secche", "fichi secchi", "bacche di goji", "goji", "cocco rape", "cocco grattugiato"),
        entry("Semi alimentari", "semi di chia", "semi di lino", "semi di girasole", "semi di zucca", "semi di sesamo", "sesamo", "semi di papavero", "semi di canapa"),
        entry("Passate, pelati e concentrati", "passata", "passata di pomodoro", "pelati", "pomodori pelati", "polpa di pomodoro", "concentrato di pomodoro", "doppio concentrato"),
        entry("Legumi in scatola e in vaso", "fagioli borlotti", "fagioli in scatola", "fagioli in lattina", "ceci in scatola", "ceci in lattina", "lenticchie in scatola", "piselli in scatola", "fagioli rossi"),
        entry("Verdure conservate, sott'oli e sottaceti", "cetriolini", "giardiniera", "cipolline", "carciofini", "funghi sottolio", "pomodori secchi", "peperoni arrostiti", "crauti", "mais in lattina", "mais in scatola"),
        entry("Olive e capperi", "olive", "olive verdi", "olive nere", "olive taggiasche", "capperi", "cucunci"),
        entry("Frutta sciroppata e puree", "pesche sciroppate", "ananas sciroppato", "purea di mela", "purea di frutta", "amarene sciroppate"),
        entry("Zuppe e piatti pronti a temperatura ambiente", "zuppa pronta", "minestrone in barattolo"),
        entry("Oli vegetali", "olio", "olio extravergine", "olio evo", "olio di oliva", "olio di semi", "olio di girasole", "olio di mais", "olio di arachidi", "olio di cocco", "olio di sesamo"),
        entry("Aceti e glasse", "aceto", "aceto balsamico", "aceto di vino", "aceto di mele", "glassa balsamica"),
        entry("Sale e pepe", "sale", "sale fino", "sale grosso", "sale marino", "sale iodato", "sale rosa", "pepe", "pepe nero", "pepe bianco"),
        entry("Spezie, erbe secche e miscele", "spezie", "curry", "curcuma", "paprika", "cannella", "noce moscata", "cumino", "zafferano", "zenzero in polvere", "chiodi di garofano", "cardamomo", "origano secco", "rosmarino secco"),
        entry("Salse fredde e dressing", "maionese", "ketchup", "senape", "salsa barbecue", "bbq", "salsa rosa", "tahina", "tabasco", "sriracha", "wasabi", "salsa tartara"),
        entry("Sughi, pesti e salse da cucina", "pesto", "pesto genovese", "pesto rosso", "pesto di pistacchio", "pesto di noci", "sugo", "sugo pronto", "ragu", "besciamella", "amatriciana", "arrabbiata", "carbonara", "salsa alfredo"),
        entry("Brodi, dadi e fondi", "dado", "dado vegetale", "dado di carne", "brodo", "brodo vegetale", "brodo di carne"),
        entry("Condimenti e ingredienti fermentati", "salsa di soia", "tamari", "miso", "teriyaki", "aceto di riso", "worcester", "colatura di alici"),
        entry("Cereali da colazione e muesli", "cereali", "corn flakes", "muesli", "granola", "fiocchi d avena", "porridge", "riso soffiato"),
        entry("Fette biscottate", "fette biscottate"),
        entry("Confetture e marmellate", "marmellata", "confettura", "composta di frutta"),
        entry("Miele e sciroppi dolcificanti", "miele", "sciroppo d acero", "sciroppo d agave", "melassa"),
        entry("Creme spalmabili", "nutella", "crema spalmabile", "crema di nocciole", "crema di pistacchio", "burro d arachidi", "burro di arachidi", "crema di mandorle", "crema speculoos"),
        entry("Zucchero e dolcificanti", "zucchero", "zucchero di canna", "zucchero a velo", "eritritolo", "stevia", "xilitolo", "dolcificante"),
        entry("Cracker e gallette", "cracker", "crackers", "gallette", "gallette di riso", "gallette di mais"),
        entry("Patatine, popcorn e snack salati", "patatine", "chips", "popcorn", "pop corn", "salatini", "pretzel", "nachos", "stuzzichini"),
        entry("Biscotti e wafer", "biscotti", "frollini", "wafer", "savoiardi", "pavesini", "cantucci", "amaretti", "oreo", "gocciole"),
        entry("Cioccolato e praline", "cioccolato", "cioccolata", "cioccolato fondente", "cioccolato al latte", "cioccolato bianco", "praline", "cioccolatini", "gianduiotti"),
        entry("Caramelle e gomme", "caramelle", "gomme da masticare", "chewing gum", "marshmallow", "liquirizia"),
        entry("Barrette e altri snack dolci", "barretta", "barrette", "barretta ai cereali", "torrone", "croccante"),
        entry("Alghe alimentari", "alga nori", "alghe", "nori", "wakame", "kombu", "spirulina"),
        entry("Surrogati e proteine vegetali secche", "granulare di soia", "bocconcini di soia", "bistecche di soia", "straccetti di soia", "muscolo di grano", "proteine di pisello", "soia disidratata"),
        entry("Prodotti dietetici e sostitutivi del pasto", "barretta sostitutiva", "pasto sostitutivo"),

        // === BEVANDE ===
        entry("Acqua naturale", "acqua", "acqua naturale", "acqua liscia", "acqua termale"),
        entry("Acqua frizzante", "acqua frizzante", "acqua gassata"),
        entry("Acqua leggermente frizzante", "acqua leggermente frizzante"),
        entry("Acque aromatizzate e funzionali", "acqua aromatizzata", "acqua con ginseng"),
        entry("Succhi 100%", "succo", "succo di frutta", "succo d arancia", "succo di mela", "succo di pera", "succo di ananas", "succo di melograno", "succo ace"),
        entry("Nettari e bevande alla frutta", "nettare", "nettare di pesca", "nettare di pera"),
        entry("Spremute", "spremuta", "spremuta d arancia"),
        entry("Smoothie e centrifugati", "smoothie", "centrifugato", "estratti"),
        entry("Cola", "cola", "coca cola", "pepsi"),
        entry("Aranciate, limonate e altre bibite gassate", "aranciata", "limonata", "chinotto", "cedrata", "gassosa", "sprite", "fanta"),
        entry("Tè e caffè freddi pronti", "te freddo", "estathe", "caffe freddo"),
        entry("Bibite non gassate", "bibita", "bibita al malto"),
        entry("Kombucha e bevande fermentate analcoliche", "kombucha", "kefir d acqua", "kvass", "te fermentato"),
        entry("Aperitivi analcolici e mocktail pronti", "aperitivo analcolico", "crodino", "sanbitter", "gingerino", "mocktail"),
        entry("Energy drink", "energy drink", "red bull", "monster"),
        entry("Bevande isotoniche e idratanti", "bevanda isotonica", "gatorade", "powerade"),
        entry("Bevande proteiche pronte", "frullato proteico pronto", "shake proteico"),
        entry("Solubili energetici o per l'idratazione", "preparato isotonico", "polase"),
        entry("Bevande di soia", "latte di soia", "bevanda di soia"),
        entry("Bevande di avena e cereali", "latte di avena", "latte d avena", "bevanda di avena", "latte di riso", "bevanda di riso", "latte di farro"),
        entry("Bevande di mandorla e frutta a guscio", "latte di mandorla", "bevanda di mandorla", "latte di nocciole", "latte di pistacchio", "latte di anacardi"),
        entry("Bevande di cocco e altre vegetali", "latte di cocco", "bevanda di cocco", "acqua di cocco", "latte vegetale", "bevanda vegetale"),
        entry("Caffè in grani e macinato", "caffe", "caffe macinato", "caffe in grani", "caffe decaffeinato"),
        entry("Capsule e cialde", "capsule", "cialde", "caffe in capsule", "caffe in cialde", "nespresso"),
        entry("Caffè solubile, orzo e succedanei", "caffe solubile", "nescafe", "orzo", "orzo solubile"),
        entry("Tè e tisane", "te", "tisana", "tisane", "camomilla", "infuso", "infusi", "matcha", "te verde", "te nero", "karkade", "rooibos"),
        entry("Cacao e preparati per bevande calde", "cacao", "cacao amaro", "cacao in polvere", "cioccolata calda", "nesquik"),
        entry("Polveri per bevande fredde", "preparato per te freddo"),
        entry("Toniche e soda", "acqua tonica", "tonica", "soda", "schweppes"),
        entry("Ginger ale e ginger beer analcolici", "ginger ale", "ginger beer"),
        entry("Sciroppi e concentrati per bevande", "sciroppo di menta", "orzata", "granatina", "sciroppo di sambuco"),
        entry("Lager e pils", "birra lager", "pils", "pilsner"),
        entry("Ale e IPA", "birra ipa", "ipa", "pale ale"),
        entry("Birre di frumento", "birra weizen", "weiss"),
        entry("Birre scure e speciali", "birra stout", "birra porter", "birra scura"),
        entry("Birre analcoliche", "birra zero", "birra analcolica", "birra senza alcol"),
        entry("Birre non specificate", "birra", "birre", "birra bionda", "birra rossa", "birra chiara"),
        entry("Vini rossi", "vino rosso", "merlot", "chianti", "cabernet", "barolo", "primitivo", "sangiovese", "nebbiolo"),
        entry("Vini bianchi", "vino bianco", "pinot grigio", "chardonnay", "sauvignon", "vermentino", "gewurztraminer"),
        entry("Vini rosati", "vino rose", "vino rosato"),
        entry("Vini frizzanti", "lambrusco", "vino frizzante"),
        entry("Spumanti e prosecco spumante", "prosecco", "spumante", "franciacorta", "champagne", "asti spumante"),
        entry("Vini dolci e passiti", "passito", "moscato", "vin santo"),
        entry("Vini fortificati", "marsala", "porto", "sherry"),
        entry("Vini dealcolati", "vino dealcolato", "vino analcolico"),
        entry("Vini non specificati", "vino"),
        entry("Bitter e aperitivi alcolici", "bitter", "aperol", "campari"),
        entry("Vermouth e vini aromatizzati", "vermouth", "martini"),
        entry("Spritz e cocktail pronti", "spritz", "negroni", "hugo"),
        entry("Sidro, idromele e altre bevande fermentate alcoliche", "sidro", "sidro di mele", "idromele"),
        entry("Grappa e acquaviti", "grappa", "acquavite"),
        entry("Gin e vodka", "gin", "vodka"),
        entry("Rum e distillati di canna", "rum"),
        entry("Whisky e whiskey", "whisky", "whiskey", "bourbon"),
        entry("Brandy e cognac", "brandy", "cognac"),
        entry("Tequila e mezcal", "tequila", "mezcal"),
        entry("Amari e digestivi", "amaro", "fernet", "montenegro", "braulio"),
        entry("Liquori all'anice", "sambuca", "anisetta"),
        entry("Liquori alla frutta, alle erbe e ai fiori", "limoncello", "nocino", "mirto", "genepy"),
        entry("Liquori cremosi", "crema di whisky", "crema di limoncello", "baileys"),
        entry("Altri distillati e liquori", "amaretto", "liquore al caffe"),

        // === PULIZIA E CONSUMABILI CASA ===
        entry("Detersivi bucato", "detersivo", "detersivo bucato", "detersivo lavatrice", "detersivo delicato", "dash", "dixan", "perlana", "pods lavatrice"),
        entry("Ammorbidenti", "ammorbidente", "ammorbidenti", "lenor", "coccolino"),
        entry("Smacchiatori e additivi", "smacchiatore", "percarbonato", "vanish", "napisan", "acchiappacolore"),
        entry("Cura della lavatrice", "pulitore lavatrice", "curalavatrice", "calgon"),
        entry("Detersivi per piatti a mano", "detersivo piatti", "detersivo per piatti", "svelto", "nelsen", "sapone piatti"),
        entry("Detersivi lavastoviglie", "detersivo lavastoviglie", "pastiglie lavastoviglie", "tablet lavastoviglie", "caps lavastoviglie", "finish", "liquido lavastoviglie"),
        entry("Sale, brillantante e cura lavastoviglie", "sale lavastoviglie", "brillantante", "curalavastoviglie"),
        entry("Pavimenti e superfici", "detersivo pavimenti", "lavapavimenti", "pulitore multiuso", "spray multiuso", "cif", "mastro lindo"),
        entry("Vetri e specchi", "detergente vetri", "vetril", "spray vetri", "pulisci vetri"),
        entry("Bagno e WC", "detergente wc", "wc net", "tavoletta wc", "anitra wc", "detergente bagno", "spray bagno"),
        entry("Cucina e forno", "pulitore forno", "pulisci forno", "spray cucina", "pulisci acciaio"),
        entry("Sgrassatori, candeggina e disinfettanti per superfici", "sgrassatore", "chanteclair", "candeggina", "varechina", "varecchina", "disinfettante", "amuchina superfici", "alcol denaturato"),
        entry("Anticalcare e disgorganti", "anticalcare", "viakal", "disgorgante", "idraulico liquido", "sturalavandini"),
        entry("Spugne, panni e pagliette", "spugna", "spugne", "spugna per piatti", "paglietta", "panno in microfibra", "panni microfibra", "straccio"),
        entry("Scope, mop e secchi", "scopa", "paletta", "mocio", "secchio", "swiffer"),
        entry("Guanti da pulizia", "guanti da pulizia", "guanti monouso", "guanti cucina", "guanti in lattice"),
        entry("Ricambi e sacchetti aspirapolvere", "sacchetti aspirapolvere"),
        entry("Carta igienica", "carta igienica", "rotoloni"),
        entry("Carta da cucina, fazzoletti e tovaglioli", "scottex", "carta cucina", "rotolo cucina", "carta assorbente", "tovaglioli", "tovaglioli di carta", "fazzoletti da tavolo"),
        entry("Sacchi rifiuti e riciclo", "sacchi spazzatura", "sacchi della spazzatura", "sacchetti spazzatura", "sacchi umido", "sacchi rifiuti", "buste spazzatura"),
        entry("Carta forno, alluminio e pellicola", "carta forno", "carta da forno", "carta alluminio", "alluminio", "stagnola", "carta stagnola", "pellicola", "pellicola trasparente", "sacchetti gelo", "sacchetti freezer"),
        entry("Stoviglie e vaschette monouso", "piatti di plastica", "piatti di carta", "bicchieri di plastica", "bicchieri di carta", "posate monouso", "vaschette alluminio", "stoviglie monouso", "cannucce", "stuzzicadenti"),
        entry("Profumi per ambienti e diffusori", "deodorante per ambienti", "profumatore ambiente", "diffusore ambiente", "incenso"),
        entry("Profumi per armadi e tessili", "profumo armadio", "sacchetti profumati", "spray tessuti"),
        entry("Assorbiumidità e neutralizzatori", "assorbiumidita", "ariasana"),
        entry("Antitarme e antinsetti per casa", "antitarme", "insetticida", "zampironi", "vape", "raid"),
        entry("Mollette, stendini e accessori", "mollette", "stendino", "stendibiancheria", "filo da stendere"),
        entry("Rulli levapelucchi", "rullo levapelucchi", "levapelucchi"),
        entry("Cura scarpe e tessili", "lucido per scarpe"),

        // === CUCINA E TAVOLA & CASA ===
        entry("Pentole e casseruole", "pentola", "pentole", "casseruola", "pentola a pressione"),
        entry("Padelle e bistecchiere", "padella", "padelle", "bistecchiera", "wok"),
        entry("Teglie, stampi e pirofile", "teglia", "teglia da forno", "pirofila", "stampo per muffin"),
        entry("Coltelli da cucina e taglieri", "tagliere", "coltello da cucina", "coltello da chef"),
        entry("Mestoli, spatole e utensili", "mestolo", "spatola da cucina"),
        entry("Grattugie, pelapatate e apriscatole", "grattugia", "pelapatate", "apriscatole"),
        entry("Colini e scolapasta", "colino", "scolapasta"),
        entry("Piatti e ciotole", "piatti piani", "piatti fondi", "ciotola da tavola"),
        entry("Posate", "posate", "set di posate", "forchette", "cucchiai"),
        entry("Bicchieri, tazze e calici", "bicchieri", "calici", "calici da vino", "tazza", "tazze", "tazzine"),
        entry("Contenitori alimentari", "contenitore ermetico", "tupperware"),
        entry("Borracce e thermos", "borraccia", "thermos"),
        entry("Caffettiere e macchine da caffè", "moka", "caffettiera", "macchina da caffe"),
        entry("Bollitori e tostapane", "bollitore", "tostapane"),
        entry("Frullatori e robot da cucina", "frullatore", "robot da cucina"),
        entry("Friggitrici e altri apparecchi di cottura", "friggitrice ad aria"),
        entry("Filtri e ricambi da cucina", "filtro caraffa", "filtro per caraffa"),
        entry("Scatole, cesti e organizer", "scatola portaoggetti", "cesto portabiancheria"),
        entry("Appendiabiti e accessori armadio", "grucce", "appendiabiti"),
        entry("Biancheria letto", "lenzuola", "federa", "copripiumino"),
        entry("Asciugamani e tessili bagno", "asciugamano", "asciugamani", "accappatoio"),
        entry("Tovaglie e tessili cucina", "tovaglia", "canovaccio", "canovacci"),
        entry("Candele decorative e portacandele", "candela", "candele"),

        // === IGIENE E CURA DELLA PERSONA ===
        entry("Dentifrici", "dentifricio", "dentifrici", "pasta dentifricia", "colgate", "mentadent", "sensodyne"),
        entry("Spazzolini e testine", "spazzolino", "spazzolini", "spazzolino da denti", "testine spazzolino"),
        entry("Filo e scovolini", "filo interdentale", "scovolino", "scovolini"),
        entry("Collutori e cura protesi", "collutorio", "listerine", "kukident"),
        entry("Saponi e detergenti mani", "sapone", "saponetta", "sapone liquido", "sapone da mani", "sapone mani"),
        entry("Bagnoschiuma e doccia", "bagnoschiuma", "docciaschiuma", "gel doccia", "bagnodoccia"),
        entry("Deodoranti", "deodorante", "deodoranti", "antitraspirante"),
        entry("Igiene intima", "detergente intimo", "sapone intimo"),
        entry("Salviette e fazzoletti personali", "fazzoletti", "fazzoletti di carta", "fazzolettini", "tempo", "salviette umidificate", "salviette rinfrescanti", "salviette intime", "cotton fioc", "bastoncini cotonati"),
        entry("Protezioni mestruali", "assorbenti", "salvaslip", "tamponi", "coppetta mestruale"),
        entry("Shampoo", "shampoo", "shampoo antiforfora", "shampoo secco"),
        entry("Balsami e maschere", "balsamo", "balsamo capelli", "maschera capelli", "olio per capelli", "olio capelli", "siero capelli"),
        entry("Styling e colorazione", "gel per capelli", "lacca", "spuma capelli", "tinta capelli"),
        entry("Spazzole e accessori capelli", "spazzola capelli", "pettine", "elastici capelli", "forcine"),
        entry("Detersione viso", "detergente viso", "latte detergente", "tonico viso", "scrub viso", "gel detergente viso"),
        entry("Creme e trattamenti", "crema viso", "crema idratante", "crema mani", "crema corpo", "crema per il corpo", "olio per il corpo", "olio corpo", "lozione corpo", "detergente corpo", "burrocacao", "balsamo labbra", "maschera viso"),
        entry("Solari e doposole", "crema solare", "protezione solare", "latte solare", "olio solare", "doposole"),
        entry("Trucco e struccanti", "acqua micellare", "struccante", "dischetti struccanti", "mascara", "rossetto", "fondotinta"),
        entry("Profumi personali", "profumo", "eau de toilette", "eau de parfum", "colonia"),
        entry("Manicure e pedicure", "smalto unghie", "acetone", "solvente unghie", "lima unghie", "tagliaunghie"),
        entry("Rasoi e lame", "rasoio", "rasoi", "lamette", "gillette"),
        entry("Schiume e dopobarba", "schiuma da barba", "gel da barba", "dopobarba"),
        entry("Prodotti e accessori depilatori", "strisce depilatorie", "ceretta", "crema depilatoria"),

        // === SALUTE E BENESSERE ===
        entry("Cerotti, garze e bende", "cerotti", "cerotto", "garze", "garza", "benda", "bende", "cotone idrofilo", "ovatta"),
        entry("Disinfettanti per la pelle", "acqua ossigenata", "betadine", "amuchina gel", "disinfettante ferite", "gel igienizzante"),
        entry("Mascherine e guanti di protezione personale", "mascherine", "ffp2"),
        entry("Termometri e strumenti di misurazione", "termometro", "termometro digitale"),
        entry("Test per uso domestico", "test gravidanza", "tampone covid", "test rapido"),
        entry("Supporti ortopedici e ausili personali", "ginocchiera", "cavigliera", "polsiera", "cerotti riscaldanti"),
        entry("Farmaci da registrare in lista", "tachipirina", "paracetamolo", "ibuprofene", "aspirina", "oki", "moment", "aulin", "sciroppo tosse", "antistaminico", "fermenti lattici", "enterogermina", "gaviscon", "maalox", "voltaren", "arnica"),
        entry("Integratori, vitamine e sali", "integratore", "integratori", "vitamina c", "vitamina d", "multivitaminico", "magnesio", "potassio", "omega 3", "melatonina", "creatina"),
        entry("Prodotti per occhi e lenti", "soluzione lenti", "soluzione contatti", "collirio"),
        entry("Prodotti per naso e gola", "spray nasale", "soluzione fisiologica", "fisiologica", "pastiglie gola", "tantum verde"),
        entry("Prodotti per incontinenza", "assorbenti per incontinenza"),

        // === INFANZIA ===
        entry("Pannolini e mutandine", "pannolini", "pannolino", "pampers", "huggies"),
        entry("Salviette e prodotti cambio", "salviette bimbo", "pasta cambio", "crema cambio", "fissan", "pasta fissan"),
        entry("Detergenti e creme bimbo", "shampoo bimbo", "schiuma bagno bimbo", "crema emolliente bimbo", "bagnetto bimbo"),
        entry("Latte per l'infanzia", "latte in polvere infanzia", "latte neonato", "latte crescita"),
        entry("Omogeneizzati e pappe", "omogeneizzato", "omogeneizzati", "pastina bimbo", "crema di riso bimbo", "omogeneizzato di mela"),
        entry("Merende per l'infanzia", "biscotti plasmon", "plasmon", "biscotti per l infanzia"),
        entry("Biberon, tettarelle e accessori pappa", "biberon", "tettarella", "tettarelle", "bavaglino"),
        entry("Ciucci e dentizione", "ciuccio", "ciucci", "succhietto"),

        // === ANIMALI ===
        entry("Secco cane", "croccantini cane", "crocchette cane", "secco cane", "croccantini"),
        entry("Umido cane", "umido cane", "bocconcini cane", "scatolette cane"),
        entry("Snack cane", "snack cane", "biscotti cane", "ossa da masticare"),
        entry("Secco gatto", "croccantini gatto", "crocchette gatto", "secco gatto"),
        entry("Umido gatto", "umido gatto", "bocconcini gatto", "pate gatto", "scatolette gatto"),
        entry("Snack gatto", "snack gatto"),
        entry("Alimenti per uccelli", "mangime per canarini", "mangime uccelli"),
        entry("Alimenti per roditori", "pellet per conigli", "fieno conigli", "fieno per conigli", "mangime per conigli", "mangime criceti"),
        entry("Alimenti per pesci e altri animali", "mangime per pesci", "mangime tartarughe"),
        entry("Lettiere e substrati", "lettiera", "sabbietta gatto", "lettiera gatto"),
        entry("Sacchetti e traversine", "sacchetti igienici cani", "traversine cani", "tappetini igienici"),
        entry("Detergenti e toelettatura", "shampoo per animali", "spazzola per animali"),
        entry("Cura e protezione animali", "antipulci", "antiparassitario cane", "antiparassitario gatto"),
        entry("Ciotole e distributori", "ciotola cane", "ciotola gatto"),
        entry("Collari, pettorine e guinzagli", "guinzaglio", "collare cane", "pettorina"),
        entry("Giochi e tiragraffi", "tiragraffi", "giochi per cane"),

        // === FERRAMENTA, ELETTRONICA, CARTOLERIA, ABBIGLIAMENTO, SPORT, GIOCHI ===
        entry("Utensili manuali", "cacciavite", "pinza", "martello", "chiave inglese"),
        entry("Elettroutensili e punte", "trapano", "punta da muro"),
        entry("Viti, chiodi e tasselli", "viti", "chiodi", "tasselli"),
        entry("Colle tecniche e sigillanti", "silicone", "super attack", "colla a caldo", "bostik"),
        entry("Nastri tecnici e isolanti", "nastro isolante", "nastro americano", "nastro carta"),
        entry("Lampadine e lampade tecniche", "lampadina", "lampadine", "lampadina led"),
        entry("Pile e batterie comuni", "pile", "batterie", "batteria", "stilo", "ministilo", "duracell"),
        entry("Prese, prolunghe e adattatori di rete", "multipresa", "ciabatta elettrica", "prolunga elettrica"),
        entry("Rubinetteria, guarnizioni e piccoli ricambi idraulici", "guarnizione", "guarnizione moka"),
        entry("Terricci e fertilizzanti", "terriccio", "terriccio universale", "concime", "fertilizzante"),
        entry("Vasi e sottovasi", "vaso da fiori", "sottovaso", "fioriera"),
        entry("Cura piante e antiparassitari", "antiparassitario piante", "concime piante", "lumachicida"),
        entry("Carbone e accendifuoco", "carbonella", "carbone barbecue", "diavolina", "accendifuoco", "fiammiferi", "accendino"),
        entry("Cavi, caricabatterie e power bank", "cavo usb", "caricabatterie", "power bank"),
        entry("Cartucce e toner", "cartuccia stampante", "toner"),
        entry("Carta da stampa ed etichette", "risma a4", "carta da stampa", "fogli a4"),
        entry("Penne e matite", "penna", exactOnly = true),
        entry("Penne e matite", "penna blu", "penna nera", "penna a sfera", "penne a sfera", "penne blu", "penne nere", "penne colorate", "penne cancellabili", "penne biro", "matita", "matite"),
        entry("Evidenziatori e pennarelli", "evidenziatore", "evidenziatori", "pennarelli"),
        entry("Quaderni e blocchi", "quaderno", "quaderni", "blocco note", "diario"),
        entry("Colle e nastri per carta", "colla", "colla stick", "scotch", "nastro adesivo"),
        entry("Intimo e calze", "calzini", "calze", "mutande"),
        entry("Scarpe e ciabatte", "scarpe", "ciabatte", "infradito"),
        entry("Libri", "libro", "libri"),
        entry("Riviste e fumetti", "rivista", "giornale", "fumetto"),
        entry("Addobbi e articoli da festa", "palloncini", "candeline", "candeline per torta"),
        entry("Biglietti e confezioni regalo", "carta regalo", "biglietto di auguri"),
    )

    data class IndexedLexiconTerm(
        val phrase: String,
        val tokens: List<String>,
        val tokenSet: Set<String>,
        val tokenInflections: List<Set<String>>,
        val targetLevel3Normalized: String,
        val exactWeight: Double,
        val tokenWeight: Double,
        val exactOnly: Boolean,
    )

    val indexedTerms: List<IndexedLexiconTerm> by lazy {
        entries.flatMap { entry ->
            val targetKey = normalizeKey(entry.targetLevel3Name)
            entry.terms.mapNotNull { rawTerm ->
                val phrase = normalizeKey(rawTerm)
                if (phrase.isEmpty()) return@mapNotNull null
                val rawTokens = WHITESPACE_REGEX.split(phrase).filter { it.isNotEmpty() }
                val hasVeganAnchor = rawTokens.any {
                    it in setOf(
                        "latte", "bevanda", "yogurt", "formaggio", "mozzarella", "ricotta",
                        "burger", "polpette", "panna", "ragu",
                        "cotoletta", "wurstel", "affettato", "besciamella", "maionese",
                    )
                }
                val hasCornettiIntegrale = rawTokens.any { it == "cornetti" || it == "cornetto" } &&
                    rawTokens.any { it == "integrali" || it == "integrale" }
                val hasVitamina = rawTokens.any { it == "vitamina" || it == "vitamine" }
                val tokens = rawTokens.filter { token ->
                    if (token in STOPWORDS) return@filter false
                    if (token in NEUTRAL_DIETARY_TOKENS) {
                        if (hasVeganAnchor && token.startsWith("vegan")) return@filter true
                        if (hasCornettiIntegrale && (token == "integrali" || token == "integrale")) return@filter true
                        return@filter false
                    }
                    token.length >= 2 ||
                        token.all { it.isDigit() } ||
                        (hasVitamina && token in VITAMIN_LETTERS)
                }
                val effectiveTokens = tokens.ifEmpty { rawTokens.filter { it !in STOPWORDS } }
                if (effectiveTokens.isEmpty()) return@mapNotNull null
                IndexedLexiconTerm(
                    phrase = phrase,
                    tokens = effectiveTokens,
                    tokenSet = effectiveTokens.toSet(),
                    tokenInflections = effectiveTokens.map { inflectionKeys(it) },
                    targetLevel3Normalized = targetKey,
                    exactWeight = entry.exactWeight,
                    tokenWeight = entry.tokenWeight,
                    exactOnly = entry.exactOnly,
                )
            }
        }
    }

    val termsByPhrase: Map<String, List<IndexedLexiconTerm>> by lazy {
        indexedTerms.groupBy { it.phrase }
    }

    val singleTermsByToken: Map<String, List<IndexedLexiconTerm>> by lazy {
        indexedTerms.filter { it.tokens.size == 1 }
            .groupBy { it.tokens.first() }
    }

    val singleTermsByInflection: Map<String, List<IndexedLexiconTerm>> by lazy {
        buildMap<String, MutableList<IndexedLexiconTerm>> {
            for (term in indexedTerms) {
                if (term.tokens.size != 1 || term.exactOnly) continue
                val base = term.tokens.first()
                for (inf in term.tokenInflections.first()) {
                    if (inf != base) {
                        getOrPut(inf) { mutableListOf() }.add(term)
                    }
                }
            }
        }
    }

    val multiTerms: List<IndexedLexiconTerm> by lazy {
        indexedTerms.filter { it.tokens.size >= 2 }
            .sortedByDescending { it.tokens.size }
    }

    /**
     * Tratti semantici associati ai Livelli 3 (per nome normalizzato), usati per
     * applicare i modificatori di contesto cross-ramo (`surgelati`, `in scatola`, `secchi`, `fresco`).
     */
    val level3TraitsByName: Map<String, Set<CategoryTrait>> = buildMap {
        fun add(name: String, vararg traits: CategoryTrait) {
            put(normalizeKey(name), traits.toSet())
        }
        add("Mele e pere", CategoryTrait.FRUIT)
        add("Agrumi", CategoryTrait.FRUIT)
        add("Frutta a nocciolo", CategoryTrait.FRUIT)
        add("Uva e fichi", CategoryTrait.FRUIT)
        add("Frutti di bosco", CategoryTrait.FRUIT)
        add("Meloni e angurie", CategoryTrait.FRUIT)
        add("Frutta tropicale ed esotica", CategoryTrait.FRUIT)
        add("Altra frutta fresca", CategoryTrait.FRUIT)
        add("Frutta tagliata e macedonie fresche", CategoryTrait.FRUIT)

        add("Insalate e ortaggi a foglia", CategoryTrait.VEGETABLE)
        add("Cavoli e crucifere", CategoryTrait.VEGETABLE)
        add("Pomodori", CategoryTrait.TOMATO, CategoryTrait.VEGETABLE)
        add("Peperoni, melanzane e zucchine", CategoryTrait.VEGETABLE)
        add("Cetrioli e zucche", CategoryTrait.VEGETABLE)
        add("Finocchi, carciofi e ortaggi a fusto", CategoryTrait.VEGETABLE)
        add("Patate e altri tuberi", CategoryTrait.POTATO, CategoryTrait.VEGETABLE)
        add("Carote, barbabietole e altre radici", CategoryTrait.VEGETABLE)
        add("Cipolle, aglio e porri", CategoryTrait.VEGETABLE)
        add("Legumi freschi", CategoryTrait.LEGUME, CategoryTrait.VEGETABLE)
        add("Altri ortaggi freschi", CategoryTrait.VEGETABLE)
        add("Funghi freschi", CategoryTrait.MUSHROOM, CategoryTrait.VEGETABLE)
        add("Erbe aromatiche fresche", CategoryTrait.HERB)
        add("Germogli e microverdure", CategoryTrait.VEGETABLE)
        add("Insalate lavate e mix", CategoryTrait.VEGETABLE)
        add("Verdure tagliate e mix da cuocere", CategoryTrait.VEGETABLE)

        add("Hamburger e polpette", CategoryTrait.BURGER_MEAT, CategoryTrait.MEAT)
        add("Carni marinate e impanate", CategoryTrait.BURGER_MEAT, CategoryTrait.MEAT)
        add("Tagli di manzo", CategoryTrait.MEAT)
        add("Tagli di vitello", CategoryTrait.MEAT)
        add("Frattaglie bovine", CategoryTrait.MEAT)
        add("Tagli di maiale", CategoryTrait.MEAT)
        add("Frattaglie suine", CategoryTrait.MEAT)
        add("Pollo", CategoryTrait.MEAT)
        add("Tacchino", CategoryTrait.MEAT)
        add("Anatra, oca e altro pollame", CategoryTrait.MEAT)
        add("Coniglio", CategoryTrait.MEAT)
        add("Agnello e ovino", CategoryTrait.MEAT)
        add("Capretto e caprino", CategoryTrait.MEAT)
        add("Selvaggina", CategoryTrait.MEAT)
        add("Equino e altre carni", CategoryTrait.MEAT)
        add("Carne macinata", CategoryTrait.MEAT)
        add("Salsicce fresche", CategoryTrait.MEAT)
        add("Spiedini e involtini", CategoryTrait.MEAT)

        add("Pesce azzurro", CategoryTrait.FISH)
        add("Tonno e pesce spada", CategoryTrait.FISH)
        add("Salmone e trota", CategoryTrait.FISH)
        add("Merluzzo e nasello", CategoryTrait.FISH)
        add("Orata, branzino e altri pesci", CategoryTrait.FISH)
        add("Cozze, vongole e altri bivalvi", CategoryTrait.SEAFOOD)
        add("Polpo, seppie e calamari", CategoryTrait.SEAFOOD)
        add("Gamberi e mazzancolle", CategoryTrait.SEAFOOD)
        add("Scampi, granchi e astici", CategoryTrait.SEAFOOD)
        add("Surimi e preparati ittici freschi", CategoryTrait.SEAFOOD)

        add("Pane in pagnotta e filoni", CategoryTrait.BREAKFAST_PASTRY)
        add("Panini e rosette", CategoryTrait.BREAKFAST_PASTRY)
        add("Pane a fette e da toast", CategoryTrait.BREAKFAST_PASTRY)
        add("Pizza e basi precotte", CategoryTrait.PIZZA)
        add("Focacce e schiacciate", CategoryTrait.PIZZA)
        add("Rustici e sfoglie salate", CategoryTrait.SAVORY_PASTRY)
        add("Cornetti e brioche", CategoryTrait.BREAKFAST_PASTRY)
        add("Torte e crostate", CategoryTrait.BREAKFAST_PASTRY)
        add("Dolci da forno e da ricorrenza", CategoryTrait.BREAKFAST_PASTRY)
        add("Impasti freschi per pizza e dolci", CategoryTrait.BREAKFAST_PASTRY)

        add("Pasta fresca non ripiena", CategoryTrait.PASTA_FRESCA)
        add("Pasta fresca ripiena", CategoryTrait.PASTA_RIPIENA)
        add("Gnocchi freschi", CategoryTrait.PASTA_RIPIENA)
        add("Pasta secca", CategoryTrait.PASTA_SECCA)

        add("Latte fresco", CategoryTrait.DAIRY_MILK)
        add("Latte UHT", CategoryTrait.DAIRY_MILK)
        add("Primi e zuppe refrigerate", CategoryTrait.SOUP_READY)
        add("Secondi pronti refrigerati", CategoryTrait.SOUP_READY)
        add("Zuppe e piatti pronti a temperatura ambiente", CategoryTrait.SOUP_READY)

        add("Legumi secchi", CategoryTrait.LEGUME)
        add("Legumi in scatola e in vaso", CategoryTrait.LEGUME)
        add("Verdure e legumi", CategoryTrait.LEGUME, CategoryTrait.VEGETABLE)
        add("Olive e capperi", CategoryTrait.OLIVE_CAPPER)
        add("Passate, pelati e concentrati", CategoryTrait.TOMATO)
        add("Frutta essiccata e disidratata", CategoryTrait.FRUIT)
        add("Frutta sciroppata e puree", CategoryTrait.FRUIT)
        add("Verdure conservate, sott'oli e sottaceti", CategoryTrait.VEGETABLE)
    }

    /**
     * Proietta il tratto semantico di un candidato alimentare sul Livello 3 appropriato
     * quando è presente un modificatore di contesto esplicito.
     */
    fun projectedLevel3Name(
        traits: Set<CategoryTrait>,
        modifier: ContextModifierKind,
        queryTokens: List<String> = emptyList(),
    ): String? = when (modifier) {
        ContextModifierKind.FROZEN -> when {
            CategoryTrait.POTATO in traits -> "Patate e contorni"
            CategoryTrait.FRUIT in traits -> "Frutta e frutti di bosco"
            CategoryTrait.LEGUME in traits || CategoryTrait.VEGETABLE in traits ||
                CategoryTrait.MUSHROOM in traits || CategoryTrait.HERB in traits -> "Verdure e legumi"
            CategoryTrait.BURGER_MEAT in traits -> "Hamburger e preparati di carne"
            CategoryTrait.MEAT in traits -> "Tagli di carne e pollame"
            CategoryTrait.SEAFOOD in traits -> "Molluschi, crostacei e preparati ittici"
            CategoryTrait.FISH in traits -> "Filetti e pesce intero"
            CategoryTrait.PIZZA in traits -> "Pizze e focacce"
            CategoryTrait.PASTA_RIPIENA in traits || CategoryTrait.PASTA_FRESCA in traits -> "Primi e pasta ripiena"
            CategoryTrait.SOUP_READY in traits -> "Zuppe e piatti unici"
            CategoryTrait.SAVORY_PASTRY in traits -> "Snack e fritti"
            CategoryTrait.BREAKFAST_PASTRY in traits -> "Pane, impasti e prodotti da colazione"
            else -> null
        }

        ContextModifierKind.CANNED_OR_JARRED -> when {
            CategoryTrait.LEGUME in traits -> "Legumi in scatola e in vaso"
            CategoryTrait.OLIVE_CAPPER in traits -> "Olive e capperi"
            CategoryTrait.TOMATO in traits -> "Passate, pelati e concentrati"
            CategoryTrait.VEGETABLE in traits || CategoryTrait.MUSHROOM in traits ||
                CategoryTrait.HERB in traits -> "Verdure conservate, sott'oli e sottaceti"
            CategoryTrait.FRUIT in traits -> "Frutta sciroppata e puree"
            CategoryTrait.FISH in traits || CategoryTrait.SEAFOOD in traits -> "Pesce in scatola o in vaso"
            CategoryTrait.MEAT in traits || CategoryTrait.BURGER_MEAT in traits -> "Carni in scatola e paté"
            CategoryTrait.SOUP_READY in traits -> "Zuppe e piatti pronti a temperatura ambiente"
            else -> null
        }

        ContextModifierKind.DRIED -> when {
            CategoryTrait.LEGUME in traits -> "Legumi secchi"
            CategoryTrait.FRUIT in traits -> "Frutta essiccata e disidratata"
            CategoryTrait.HERB in traits -> "Spezie, erbe secche e miscele"
            CategoryTrait.FISH in traits -> "Pesce salato ed essiccato"
            CategoryTrait.TOMATO in traits || CategoryTrait.VEGETABLE in traits ||
                CategoryTrait.MUSHROOM in traits -> "Verdure conservate, sott'oli e sottaceti"
            else -> null
        }

        ContextModifierKind.FRESH -> when {
            CategoryTrait.LEGUME in traits -> "Legumi freschi"
            CategoryTrait.PASTA_SECCA in traits -> "Pasta fresca non ripiena"
            CategoryTrait.DAIRY_MILK in traits -> "Latte fresco"
            CategoryTrait.VEGETABLE in traits && queryTokens.any { it.startsWith("pisell") || it.startsWith("fagiolin") || it.startsWith("fav") || it.startsWith("taccol") } ->
                "Legumi freschi"
            else -> null
        }

        else -> null
    }

    private fun entry(
        targetLevel3Name: String,
        vararg terms: String,
        exactWeight: Double = 0.90,
        tokenWeight: Double = 0.75,
        exactOnly: Boolean = false,
    ): LexiconEntry = LexiconEntry(
        terms = terms.toSet(),
        targetLevel3Name = targetLevel3Name,
        exactWeight = exactWeight,
        tokenWeight = tokenWeight,
        exactOnly = exactOnly,
    )
}
