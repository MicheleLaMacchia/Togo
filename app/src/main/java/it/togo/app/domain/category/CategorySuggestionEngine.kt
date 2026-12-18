package it.togo.app.domain.category

import it.togo.app.domain.catalog.ProductNameNormalizer
import it.togo.app.domain.category.SemanticCategoryLexicon.CategoryTrait
import it.togo.app.domain.category.SemanticCategoryLexicon.ContextModifierKind
import it.togo.app.domain.model.CanonicalProduct
import it.togo.app.domain.model.CategorySuggestion
import it.togo.app.domain.model.CategorySuggestionResult
import it.togo.app.domain.model.LearnedRule
import it.togo.app.domain.model.SuggestionConfidence
import it.togo.app.domain.model.SuggestionReason
import it.togo.app.domain.model.TaxonomyLevel
import it.togo.app.domain.repository.CatalogRepository
import it.togo.app.domain.repository.LearnedRulesRepository
import kotlinx.coroutines.flow.first

/**
 * Motore offline deterministico per la classificazione dei prodotti in L1 › L2 › L3.
 *
 * Combina:
 * - lessico semantico curato italiano ([SemanticCategoryLexicon]);
 * - modificatori di contesto (`surgelato`, `in scatola`, `secco`, `fresco`, non-food, pet, infanzia);
 * - match sui prodotti canonici e sinonimi del catalogo;
 * - regole apprese (`LEARNED_RULE`) e prodotti creati dall'utente;
 * - match sui nomi tassonomici (incluso l'indizio vocale di reparto [hint]).
 *
 * Nessuna dipendenza Android e nessun accesso di rete. Tutti i Livelli 3 sono
 * risolti dinamicamente per nome normalizzato sulla tassonomia caricata.
 */
class CategorySuggestionEngine(
    private val catalogRepository: CatalogRepository,
    private val learnedRulesRepository: LearnedRulesRepository? = null,
) {

    @Volatile
    private var cachedCatalog: IndexedCatalog? = null

    /**
     * Propone fino a 3 categorie (`L1 › L2 › L3`) ordinate per rilevanza per [rawProductName].
     */
    suspend fun suggest(
        rawProductName: String,
        hint: String? = null,
    ): CategorySuggestionResult {
        val parsed = SemanticCategoryLexicon.parseQuery(rawProductName, additionalModifierSource = hint)
        if (parsed.normalizedPhrase.isEmpty()) {
            return CategorySuggestionResult(
                query = rawProductName,
                suggestions = emptyList(),
                topConfidence = SuggestionConfidence.LOW,
            )
        }

        val catalog = loadIndexedCatalog()
        if (catalog.level3Nodes.isEmpty()) {
            return CategorySuggestionResult(
                query = rawProductName,
                suggestions = emptyList(),
                topConfidence = SuggestionConfidence.LOW,
            )
        }

        val scores = HashMap<Long, CandidateScore>()
        fun acc(level3Id: Long): CandidateScore = scores.getOrPut(level3Id) { CandidateScore(level3Id) }

        val tokensResolvedByLexicon = mutableSetOf<String>()
        val consumedByMultiLexicon = mutableSetOf<String>()
        val multiLexiconTargetByToken = mutableMapOf<String, MutableSet<Long>>()

        // 1. Lessico semantico curato: prima match multi-termine (frasi/composti)
        scoreMultiWordLexicon(
            parsed = parsed,
            catalog = catalog,
            acc = ::acc,
            tokensResolvedByLexicon = tokensResolvedByLexicon,
            consumedByMultiLexicon = consumedByMultiLexicon,
            multiLexiconTargetByToken = multiLexiconTargetByToken,
        )

        // 1b. Lessico semantico curato: match su singolo token (prima testa, poi coda)
        val headResolvedSelfContained = scoreSingleWordLexicon(
            parsed = parsed,
            catalog = catalog,
            consumedByMultiLexicon = consumedByMultiLexicon,
            multiLexiconTargetByToken = multiLexiconTargetByToken,
            tokensResolvedByLexicon = tokensResolvedByLexicon,
            acc = ::acc,
        )

        // 2. Match su prodotti canonici e sinonimi del catalogo
        scoreCatalogProducts(
            parsed = parsed,
            catalog = catalog,
            tokensResolvedByLexicon = tokensResolvedByLexicon,
            consumedByMultiLexicon = consumedByMultiLexicon,
            headResolvedSelfContained = headResolvedSelfContained,
            acc = ::acc,
        )

        // 3. Match sui nomi della tassonomia L3 / L2 / L1 dal nome prodotto
        scoreTaxonomyNames(
            parsed = parsed,
            catalog = catalog,
            acc = ::acc,
        )

        // 4. Regole apprese esistenti
        scoreLearnedRules(
            parsed = parsed,
            catalog = catalog,
            acc = ::acc,
        )

        // 5. Modificatori di contesto (proiezioni cross-ramo, boost e penalità)
        applyContextModifiers(
            parsed = parsed,
            catalog = catalog,
            scores = scores,
            acc = ::acc,
        )

        // 6. Indizio vocale/reparto (hint)
        if (!hint.isNullOrBlank()) {
            applyHint(
                hint = hint,
                catalog = catalog,
                scores = scores,
                acc = ::acc,
            )
        }

        val ranked = scores.values
            .mapNotNull { candidate ->
                val node = catalog.level3ById[candidate.level3Id] ?: return@mapNotNull null
                val raw = candidate.rawTotal()
                if (raw < MIN_RELEVANCE_THRESHOLD) return@mapNotNull null
                ScoredCandidate(node = node, candidate = candidate, rawScore = raw)
            }
            .sortedWith(
                compareByDescending<ScoredCandidate> { it.rawScore }
                    .thenByDescending { it.candidate.hasContextProjection }
                    .thenByDescending { it.candidate.hasExactLexiconHit }
                    .thenByDescending { it.candidate.hasExactCatalogHit }
                    .thenByDescending { it.node.productCount > 0 }
                    .thenBy { it.node.level1.sortOrder }
                    .thenBy { it.node.level2.sortOrder }
                    .thenBy { it.node.level3.sortOrder }
                    .thenByDescending { it.node.productCount }
                    .thenBy { it.node.level3.id },
            )
            .distinctBy { it.node.level3.id }
            .take(MAX_SUGGESTIONS)

        val suggestions = ranked.map { item ->
            val clampedScore = item.rawScore.coerceIn(0.0, 1.0)
            val confidence = confidenceForScore(clampedScore)
            val isIceCreamQuery = parsed.contentTokens.any {
                it.startsWith("gelat") && !it.startsWith("gelatin")
            }
            val reason = pickReason(
                candidate = item.candidate,
                parsedModifiers = parsed.activeModifiers,
                isIceCreamQuery = isIceCreamQuery,
            )
            CategorySuggestion(
                level1Id = item.node.level1.id,
                level1Name = item.node.level1.name,
                level2Id = item.node.level2.id,
                level2Name = item.node.level2.name,
                level3Id = item.node.level3.id,
                level3Name = item.node.level3.name,
                confidence = confidence,
                score = clampedScore,
                reason = reason,
                exampleProducts = catalog.examplesByLevel3Id[item.node.level3.id].orEmpty().take(MAX_EXAMPLES),
            )
        }

        return CategorySuggestionResult(
            query = rawProductName,
            suggestions = suggestions,
            topConfidence = suggestions.firstOrNull()?.confidence ?: SuggestionConfidence.LOW,
        )
    }

    /**
     * Eredita la categoria completa (`L1 › L2 › L3`) e gli esempi da un prodotto canonico scelto.
     */
    suspend fun suggestFromProduct(product: CanonicalProduct?): CategorySuggestion? {
        if (product == null) return null
        val catalog = loadIndexedCatalog()
        val node = catalog.level3ById[product.level3Id] ?: return null
        return CategorySuggestion(
            level1Id = node.level1.id,
            level1Name = node.level1.name,
            level2Id = node.level2.id,
            level2Name = node.level2.name,
            level3Id = node.level3.id,
            level3Name = node.level3.name,
            confidence = SuggestionConfidence.HIGH,
            score = 1.0,
            reason = SuggestionReason.CATALOG_PRODUCT_MATCH,
            exampleProducts = catalog.examplesByLevel3Id[node.level3.id].orEmpty().take(MAX_EXAMPLES),
        )
    }

    /**
     * Risolve dinamicamente la categoria di parcheggio `"Classifica dopo"` sulla tassonomia caricata
     * (`"Alimentari da classificare"` o `"Non alimentari da classificare"`).
     */
    suspend fun resolveUnclassifiedSuggestion(isFood: Boolean = true): CategorySuggestion? {
        val targetName = if (isFood) {
            SemanticCategoryLexicon.FOOD_UNCLASSIFIED_LEVEL3_NAME
        } else {
            SemanticCategoryLexicon.NON_FOOD_UNCLASSIFIED_LEVEL3_NAME
        }
        val catalog = loadIndexedCatalog()
        val node = catalog.level3ByNormalizedName[SemanticCategoryLexicon.normalizeKey(targetName)]
            ?.firstOrNull()
            ?: return null
        return CategorySuggestion(
            level1Id = node.level1.id,
            level1Name = node.level1.name,
            level2Id = node.level2.id,
            level2Name = node.level2.name,
            level3Id = node.level3.id,
            level3Name = node.level3.name,
            confidence = SuggestionConfidence.HIGH,
            score = 1.0,
            reason = SuggestionReason.TAXONOMY_NAME_MATCH,
            exampleProducts = catalog.examplesByLevel3Id[node.level3.id].orEmpty().take(MAX_EXAMPLES),
        )
    }

    /**
     * Cerca prodotti canonici simili per la funzione `"Simile a…"` riusando [CatalogRepository.search].
     */
    suspend fun searchSimilarProducts(
        query: String,
        limit: Int = DEFAULT_SIMILAR_LIMIT,
    ): List<CanonicalProduct> {
        if (limit <= 0) return emptyList()
        val trimmed = WHITESPACE_REGEX.replace(query.trim(), " ")
        val normalizedQuery = ProductNameNormalizer.normalize(trimmed)
        if (normalizedQuery.length < MIN_SIMILAR_QUERY_LENGTH) return emptyList()

        val rawResults = catalogRepository.search(trimmed).first()
        if (rawResults.isEmpty()) return emptyList()

        val catalog = loadIndexedCatalog()
        val queryTokens = SemanticCategoryLexicon.normalizeKey(trimmed)
            .split(' ')
            .filter { it.isNotEmpty() }

        return rawResults
            .distinctBy { it.id }
            .map { product ->
                val node = catalog.level3ById[product.level3Id]
                if (node != null && (product.level3Name == null || product.level2Name == null || product.level1Name == null)) {
                    product.copy(
                        level1Id = product.level1Id ?: node.level1.id,
                        level1Name = product.level1Name ?: node.level1.name,
                        level2Id = product.level2Id ?: node.level2.id,
                        level2Name = product.level2Name ?: node.level2.name,
                        level3Name = product.level3Name ?: node.level3.name,
                    )
                } else {
                    product
                }
            }
            .sortedWith(
                compareBy<CanonicalProduct> { product ->
                    val nameNorm = ProductNameNormalizer.normalize(product.name)
                    when {
                        nameNorm == normalizedQuery -> 0
                        nameNorm.startsWith(normalizedQuery) -> 1
                        queryTokens.isNotEmpty() && queryTokens.all { qt ->
                            SemanticCategoryLexicon.normalizeKey(product.name).split(' ').contains(qt)
                        } -> 2
                        nameNorm.contains(normalizedQuery) -> 3
                        else -> 4
                    }
                }
                    .thenBy { it.isUserDefined }
                    .thenBy { it.name.length }
                    .thenBy { ProductNameNormalizer.normalize(it.name) },
            )
            .take(limit)
    }

    /**
     * Restituisce fino a [limit] prodotti canonici di esempio già presenti nel Livello 3 [level3Id].
     */
    suspend fun examplesForLevel3(
        level3Id: Long,
        limit: Int = MAX_EXAMPLES,
    ): List<String> {
        if (limit <= 0) return emptyList()
        val catalog = loadIndexedCatalog()
        return catalog.examplesByLevel3Id[level3Id].orEmpty().take(limit)
    }

    private fun scoreMultiWordLexicon(
        parsed: SemanticCategoryLexicon.ParsedQuery,
        catalog: IndexedCatalog,
        acc: (Long) -> CandidateScore,
        tokensResolvedByLexicon: MutableSet<String>,
        consumedByMultiLexicon: MutableSet<String>,
        multiLexiconTargetByToken: MutableMap<String, MutableSet<Long>>,
    ) {
        val contentTokens = parsed.contentTokens
        if (contentTokens.isEmpty()) return
        val contentInflections = contentTokens.map { SemanticCategoryLexicon.inflectionKeys(it) }
        val headSet = parsed.headTokens.toSet()

        // Controllo diretto della frase intera
        val exactPhraseMatches = SemanticCategoryLexicon.termsByPhrase[parsed.normalizedPhrase].orEmpty()
        for (entry in exactPhraseMatches) {
            val targetNodes = catalog.level3ByNormalizedName[entry.targetLevel3Normalized] ?: continue
            for (node in targetNodes) {
                val candidate = acc(node.level3.id)
                val weight = if (entry.tokens.size >= 2) MULTI_WORD_EXACT_WEIGHT else entry.exactWeight
                if (weight > candidate.lexiconScore) {
                    candidate.lexiconScore = weight
                    candidate.hasExactLexiconHit = true
                }
                if (entry.tokens.size >= 2) {
                    for (t in contentTokens) {
                        consumedByMultiLexicon += t
                        multiLexiconTargetByToken.getOrPut(t) { mutableSetOf() }.add(node.level3.id)
                    }
                }
                tokensResolvedByLexicon += contentTokens
            }
        }

        if (contentTokens.size < 2) return

        for (entry in SemanticCategoryLexicon.multiTerms) {
            if (entry.tokens.size > contentTokens.size) continue
            val targetNodes = catalog.level3ByNormalizedName[entry.targetLevel3Normalized] ?: continue

            val matchedQueryIndices = mutableListOf<Int>()
            var allEntryTokensMatched = true
            var usedOnlyExactTokens = true
            var searchFrom = 0

            for (ei in entry.tokens.indices) {
                val entryToken = entry.tokens[ei]
                val entryInf = entry.tokenInflections[ei]
                var matchedIdx = -1
                var matchedExact = false

                for (qi in searchFrom until contentTokens.size) {
                    if (contentTokens[qi] == entryToken) {
                        matchedIdx = qi
                        matchedExact = true
                        break
                    } else if (!entry.exactOnly && contentInflections[qi].any { it in entryInf }) {
                        matchedIdx = qi
                        matchedExact = false
                        break
                    }
                }

                if (matchedIdx < 0) {
                    allEntryTokensMatched = false
                    break
                }
                matchedQueryIndices += matchedIdx
                if (!matchedExact) usedOnlyExactTokens = false
                searchFrom = matchedIdx + 1
            }

            if (!allEntryTokensMatched) continue

            val matchedTokens = matchedQueryIndices.map { contentTokens[it] }
            val startsAtHead = matchedTokens.any { it in headSet }
            val coverage = entry.tokens.size.toDouble() / contentTokens.size.toDouble()
            val score = when {
                entry.tokens.size == contentTokens.size && usedOnlyExactTokens -> MULTI_WORD_EXACT_WEIGHT
                entry.tokens.size == contentTokens.size -> 0.90
                startsAtHead -> (0.84 + 0.08 * coverage).coerceAtMost(0.92)
                else -> (0.72 + 0.10 * coverage).coerceAtMost(0.84)
            }

            for (node in targetNodes) {
                val candidate = acc(node.level3.id)
                if (score > candidate.lexiconScore) {
                    candidate.lexiconScore = score
                    candidate.hasExactLexiconHit = usedOnlyExactTokens
                }
                for (mt in matchedTokens) {
                    consumedByMultiLexicon += mt
                    tokensResolvedByLexicon += mt
                    multiLexiconTargetByToken.getOrPut(mt) { mutableSetOf() }.add(node.level3.id)
                }
            }
        }
    }

    private fun scoreSingleWordLexicon(
        parsed: SemanticCategoryLexicon.ParsedQuery,
        catalog: IndexedCatalog,
        consumedByMultiLexicon: Set<String>,
        multiLexiconTargetByToken: Map<String, Set<Long>>,
        tokensResolvedByLexicon: MutableSet<String>,
        acc: (Long) -> CandidateScore,
    ): Boolean {
        val contentTokens = parsed.contentTokens
        if (contentTokens.isEmpty()) return false
        val headTokens = parsed.headTokens
        val headSet = headTokens.toSet()
        val hasCornettiBakeryCue = contentTokens.contains("cornetti") &&
            parsed.allTokens.any { it in SemanticCategoryLexicon.CORNETTI_BAKERY_CUES }
        val legumiFreschiKey = SemanticCategoryLexicon.normalizeKey("Legumi freschi")
        val cornettiBriocheKey = SemanticCategoryLexicon.normalizeKey("Cornetti e brioche")

        fun scoreToken(index: Int, token: String, headResolvedSelfContained: Boolean) {
            val isHead = !parsed.hasPrepositionSplit || index < headTokens.size
            val isPrimaryHead = index == 0 || (headTokens.size == 1 && isHead)
            val inflections = SemanticCategoryLexicon.inflectionKeys(token)

            val candidateEntries = buildList {
                val seen = HashSet<SemanticCategoryLexicon.IndexedLexiconTerm>()
                SemanticCategoryLexicon.singleTermsByToken[token]?.forEach { entry ->
                    if (seen.add(entry)) add(entry to true)
                }
                SemanticCategoryLexicon.singleTermsByInflection[token]?.forEach { entry ->
                    if (!entry.exactOnly && seen.add(entry)) add(entry to false)
                }
                for (inf in inflections) {
                    if (inf == token) continue
                    SemanticCategoryLexicon.singleTermsByToken[inf]?.forEach { entry ->
                        if (!entry.exactOnly && seen.add(entry)) add(entry to false)
                    }
                    SemanticCategoryLexicon.singleTermsByInflection[inf]?.forEach { entry ->
                        if (!entry.exactOnly && seen.add(entry)) add(entry to false)
                    }
                }
            }

            for ((entry, isExactToken) in candidateEntries) {
                if (hasCornettiBakeryCue && token == "cornetti" && entry.targetLevel3Normalized == legumiFreschiKey) {
                    continue
                }
                val targetNodes = catalog.level3ByNormalizedName[entry.targetLevel3Normalized] ?: continue

                for (node in targetNodes) {
                    var score = when {
                        contentTokens.size == 1 -> if (isExactToken) entry.exactWeight else 0.86
                        isPrimaryHead -> if (isExactToken) entry.exactWeight else 0.84
                        isHead -> if (isExactToken) entry.tokenWeight else 0.72
                        parsed.hasPrepositionSplit && headResolvedSelfContained -> entry.exactWeight * 0.35
                        parsed.hasPrepositionSplit && headTokens.any { it in SemanticCategoryLexicon.CARRIER_HEAD_NOUNS } ->
                            if (isExactToken) 0.86 else 0.80
                        else -> 0.58
                    }

                    // Se il token fa già parte di una frase multi-termine risolta su un altro L3
                    // (es. "pasta sfoglia" -> Impasti freschi), riduci il singolo token "pasta" -> Pasta secca.
                    val multiTargets = multiLexiconTargetByToken[token]
                    if (token in consumedByMultiLexicon && multiTargets != null && node.level3.id !in multiTargets) {
                        score *= 0.45
                    }

                    val candidate = acc(node.level3.id)
                    if (score > candidate.lexiconScore) {
                        candidate.lexiconScore = score
                        if (isExactToken && isHead) {
                            candidate.hasExactLexiconHit = true
                        }
                    }

                    if (isHead || !parsed.hasPrepositionSplit) {
                        tokensResolvedByLexicon += token
                    }
                }
            }

            if (hasCornettiBakeryCue && token == "cornetti") {
                catalog.level3ByNormalizedName[cornettiBriocheKey]?.forEach { node ->
                    val candidate = acc(node.level3.id)
                    if (0.94 > candidate.lexiconScore) {
                        candidate.lexiconScore = 0.94
                        candidate.hasExactLexiconHit = true
                    }
                    tokensResolvedByLexicon += token
                }
            }
        }

        // Pass 1: risolvi i token di testa prima della coda
        val splitHeadCount = if (parsed.hasPrepositionSplit) headTokens.size else contentTokens.size
        for (i in 0 until splitHeadCount) {
            scoreToken(index = i, token = contentTokens[i], headResolvedSelfContained = false)
        }

        val headResolvedSelfContained = parsed.hasPrepositionSplit &&
            (
                headTokens.all { it in consumedByMultiLexicon } ||
                    headTokens.none { it in SemanticCategoryLexicon.CARRIER_HEAD_NOUNS }
                ) &&
            headTokens.any { it in tokensResolvedByLexicon }

        // Pass 2: risolvi i token di coda dopo preposizione usando headResolvedSelfContained
        if (parsed.hasPrepositionSplit) {
            for (i in splitHeadCount until contentTokens.size) {
                scoreToken(index = i, token = contentTokens[i], headResolvedSelfContained = headResolvedSelfContained)
            }
        }

        return headResolvedSelfContained
    }

    private fun scoreCatalogProducts(
        parsed: SemanticCategoryLexicon.ParsedQuery,
        catalog: IndexedCatalog,
        tokensResolvedByLexicon: Set<String>,
        consumedByMultiLexicon: Set<String>,
        headResolvedSelfContained: Boolean,
        acc: (Long) -> CandidateScore,
    ) {
        val queryTokens = parsed.contentTokens
        if (queryTokens.isEmpty()) return
        val queryInflections = queryTokens.map { SemanticCategoryLexicon.inflectionKeys(it) }
        val queryDimStems = queryTokens.map { SemanticCategoryLexicon.diminutiveStem(it) }
        val headSet = parsed.headTokens.toSet()

        for (product in catalog.products) {
            var bestScore = 0.0
            var bestIsExact = false

            // 1) Nome canonico del prodotto
            val (nameScore, nameExact) = matchTokenLists(
                queryPhrase = parsed.normalizedPhrase,
                queryTokens = queryTokens,
                queryInflections = queryInflections,
                queryDimStems = queryDimStems,
                headSet = headSet,
                hasPrepositionSplit = parsed.hasPrepositionSplit,
                headResolvedSelfContained = headResolvedSelfContained,
                tokensResolvedByLexicon = tokensResolvedByLexicon,
                consumedByMultiLexicon = consumedByMultiLexicon,
                targetPhrase = product.normalizedName,
                targetTokens = product.tokens,
                targetInflections = product.inflections,
                targetDimStems = product.dimStems,
                maxExactScore = 0.85,
            )
            if (nameScore > bestScore) {
                bestScore = nameScore
                bestIsExact = nameExact
            }

            // 2) Sinonimi puliti del prodotto
            for (syn in product.synonyms) {
                val (synScore, synExact) = matchTokenLists(
                    queryPhrase = parsed.normalizedPhrase,
                    queryTokens = queryTokens,
                    queryInflections = queryInflections,
                    queryDimStems = queryDimStems,
                    headSet = headSet,
                    hasPrepositionSplit = parsed.hasPrepositionSplit,
                    headResolvedSelfContained = headResolvedSelfContained,
                    tokensResolvedByLexicon = tokensResolvedByLexicon,
                    consumedByMultiLexicon = consumedByMultiLexicon,
                    targetPhrase = syn.phrase,
                    targetTokens = syn.tokens,
                    targetInflections = syn.inflections,
                    targetDimStems = syn.dimStems,
                    maxExactScore = 0.82,
                )
                if (synScore > bestScore) {
                    bestScore = synScore
                    bestIsExact = synExact
                }
            }

            if (bestScore > 0.0) {
                val candidate = acc(product.product.level3Id)
                if (bestScore > candidate.catalogScore) {
                    candidate.catalogScore = bestScore
                    if (bestIsExact) {
                        candidate.hasExactCatalogHit = true
                    }
                }
                if (product.product.isUserDefined && bestScore >= 0.50) {
                    candidate.userHistoryScore = maxOf(candidate.userHistoryScore, USER_HISTORY_BONUS)
                    candidate.hasUserDefinedMatch = true
                }
            }
        }
    }

    private fun matchTokenLists(
        queryPhrase: String,
        queryTokens: List<String>,
        queryInflections: List<Set<String>>,
        queryDimStems: List<String?>,
        headSet: Set<String>,
        hasPrepositionSplit: Boolean,
        headResolvedSelfContained: Boolean,
        tokensResolvedByLexicon: Set<String>,
        consumedByMultiLexicon: Set<String>,
        targetPhrase: String,
        targetTokens: List<String>,
        targetInflections: List<Set<String>>,
        targetDimStems: List<String?>,
        maxExactScore: Double,
    ): Pair<Double, Boolean> {
        if (targetTokens.isEmpty()) return 0.0 to false

        if (queryPhrase == targetPhrase) {
            return maxExactScore to true
        }

        var matchedQueryCount = 0
        var matchedHeadCount = 0
        var matchedTargetCount = 0
        var matchedViaDirectCount = 0
        var matchedNonModifierCount = 0
        var allMatchedViaExactOrInflection = true

        val hasNonModifierQueryTokens = queryTokens.any { it !in STATE_MODIFIER_TOKENS }
        val matchedTargetIndices = BooleanArray(targetTokens.size)

        for (qi in queryTokens.indices) {
            val qt = queryTokens[qi]
            val qInf = queryInflections[qi]
            val qDim = queryDimStems[qi]
            var matchedThisQuery = false
            var matchedViaDirect = false
            var matchedViaDim = false

            for (ti in targetTokens.indices) {
                val tt = targetTokens[ti]
                val tInf = targetInflections[ti]
                val tDim = targetDimStems[ti]

                val directMatch = qt == tt || qInf.any { it in tInf } || tInf.any { it in qInf }
                if (directMatch) {
                    matchedThisQuery = true
                    matchedViaDirect = true
                    matchedTargetIndices[ti] = true
                } else if (qt !in tokensResolvedByLexicon) {
                    // Regola anti-falso-amico: la radice diminutiva (es. fagiolini -> fagiol)
                    // si usa solo se il token non è già risolto con esattezza dal lessico.
                    val dimMatch = (qDim != null && (tt.startsWith(qDim) || tDim == qDim)) ||
                        (tDim != null && qt.startsWith(tDim))
                    if (dimMatch) {
                        matchedThisQuery = true
                        matchedViaDim = true
                        matchedTargetIndices[ti] = true
                    }
                }
            }

            if (matchedThisQuery) {
                matchedQueryCount++
                if (qt in headSet) matchedHeadCount++
                if (qt !in STATE_MODIFIER_TOKENS) matchedNonModifierCount++
                if (matchedViaDirect) {
                    matchedViaDirectCount++
                } else if (matchedViaDim) {
                    allMatchedViaExactOrInflection = false
                }
            }
        }

        if (matchedQueryCount == 0) return 0.0 to false
        if (hasNonModifierQueryTokens && matchedNonModifierCount == 0) return 0.0 to false

        for (flag in matchedTargetIndices) {
            if (flag) matchedTargetCount++
        }

        // Se ha matchato solo la coda dopo preposizione mentre la testa è autonoma
        // (es. "pistacchio" in "pesto di pistacchio"), smorza fortemente il match catalogo.
        if (hasPrepositionSplit && headResolvedSelfContained && matchedHeadCount == 0) {
            return 0.25 to false
        }

        val targetCoverage = matchedTargetCount.toDouble() / targetTokens.size.toDouble()
        val queryCoverage = matchedQueryCount.toDouble() / queryTokens.size.toDouble()
        val headMatchesTargetHead = targetTokens.first() in headSet ||
            queryTokens.indices.any { i ->
                queryTokens[i] in headSet && targetTokens.first() in queryInflections[i]
            }

        if (matchedViaDirectCount == 0) {
            val dimScore = (0.36 + 0.14 * minOf(targetCoverage, queryCoverage)).coerceAtMost(0.48)
            return dimScore to false
        }

        var score = when {
            targetCoverage == 1.0 && queryCoverage == 1.0 && (!hasPrepositionSplit || headMatchesTargetHead) ->
                maxExactScore
            targetCoverage == 1.0 && matchedHeadCount > 0 ->
                (0.76 + 0.07 * queryCoverage).coerceAtMost(maxExactScore)
            queryCoverage == 1.0 && headMatchesTargetHead ->
                (0.74 + 0.08 * targetCoverage).coerceAtMost(0.84)
            headMatchesTargetHead ->
                (0.62 + 0.14 * targetCoverage + 0.06 * queryCoverage).coerceAtMost(0.80)
            matchedHeadCount > 0 ->
                (0.55 + 0.15 * minOf(targetCoverage, queryCoverage)).coerceAtMost(0.75)
            else ->
                (0.42 + 0.18 * minOf(targetCoverage, queryCoverage)).coerceAtMost(0.62)
        }

        // Evita che un match di parola singola scavalchi un composto già consumato
        if (targetTokens.size == 1 && queryTokens.size > 1 && targetTokens.first() in consumedByMultiLexicon) {
            score *= 0.55
        }

        val isExact = allMatchedViaExactOrInflection &&
            targetCoverage == 1.0 &&
            queryCoverage == 1.0 &&
            (!hasPrepositionSplit || headMatchesTargetHead)
        return score to isExact
    }

    private fun scoreTaxonomyNames(
        parsed: SemanticCategoryLexicon.ParsedQuery,
        catalog: IndexedCatalog,
        acc: (Long) -> CandidateScore,
    ) {
        val queryTokens = parsed.contentTokens
        if (queryTokens.isEmpty()) return
        val nonModifierTokens = queryTokens.filter { it !in STATE_MODIFIER_TOKENS }
        val effectiveTokens = nonModifierTokens.ifEmpty { queryTokens }
        val queryInflections = effectiveTokens.map { SemanticCategoryLexicon.inflectionKeys(it) }

        for (node in catalog.level3Nodes) {
            if (parsed.normalizedPhrase == node.l3Norm) {
                val candidate = acc(node.level3.id)
                candidate.taxonomyScore = maxOf(candidate.taxonomyScore, 0.75)
                continue
            }

            if (node.l3Tokens.isNotEmpty()) {
                val l3Matches = countTokenOverlap(effectiveTokens, queryInflections, node.l3Tokens, node.l3Inflections)
                if (l3Matches > 0) {
                    val l3Coverage = l3Matches.toDouble() / node.l3Tokens.size.toDouble()
                    val qCoverage = l3Matches.toDouble() / effectiveTokens.size.toDouble()
                    val score = (0.45 + 0.25 * maxOf(l3Coverage, qCoverage)).coerceAtMost(0.74)
                    val candidate = acc(node.level3.id)
                    if (score > candidate.taxonomyScore) {
                        candidate.taxonomyScore = score
                    }
                    continue
                }
            }

            val l2Matches = countTokenOverlap(effectiveTokens, queryInflections, node.l2Tokens, node.l2Inflections)
            if (l2Matches > 0 && node.l2Tokens.isNotEmpty()) {
                val l2Coverage = l2Matches.toDouble() / node.l2Tokens.size.toDouble()
                val base = if (l2Coverage >= 0.8) 0.54 else 0.45
                val tieBonus = if (node.isGenericCatchAll) 0.03 else 0.0
                val candidate = acc(node.level3.id)
                candidate.taxonomyScore = maxOf(candidate.taxonomyScore, base + tieBonus)
            }
        }
    }

    private fun scoreLearnedRules(
        parsed: SemanticCategoryLexicon.ParsedQuery,
        catalog: IndexedCatalog,
        acc: (Long) -> CandidateScore,
    ) {
        if (catalog.activeRules.isEmpty()) return
        val queryTokens = parsed.contentTokens
        val headSet = parsed.headTokens.toSet()

        for (rule in catalog.activeRules) {
            val node = catalog.level3ById[rule.level3Id] ?: continue
            val ruleNorm = SemanticCategoryLexicon.normalizeKey(rule.userExpression)
            if (ruleNorm.isEmpty()) continue

            val candidate = acc(node.level3.id)
            if (ruleNorm == parsed.normalizedPhrase) {
                val existingBase = maxOf(candidate.lexiconScore, candidate.catalogScore, candidate.taxonomyScore)
                candidate.userHistoryScore = if (existingBase >= 0.50) {
                    maxOf(candidate.userHistoryScore, USER_HISTORY_BONUS)
                } else {
                    maxOf(candidate.userHistoryScore, 0.56)
                }
                continue
            }

            val ruleParsed = SemanticCategoryLexicon.parseQuery(rule.userExpression)
            if (ruleParsed.contentTokens.isNotEmpty() && queryTokens.isNotEmpty()) {
                val overlap = ruleParsed.contentTokens.count { it in headSet || it in queryTokens }
                if (overlap == ruleParsed.contentTokens.size && overlap >= 1) {
                    val existingBase = maxOf(candidate.lexiconScore, candidate.catalogScore, candidate.taxonomyScore)
                    candidate.userHistoryScore = if (existingBase >= 0.50) {
                        maxOf(candidate.userHistoryScore, USER_HISTORY_BONUS)
                    } else {
                        maxOf(candidate.userHistoryScore, 0.48)
                    }
                }
            }
        }
    }

    private fun applyContextModifiers(
        parsed: SemanticCategoryLexicon.ParsedQuery,
        catalog: IndexedCatalog,
        scores: Map<Long, CandidateScore>,
        acc: (Long) -> CandidateScore,
    ) {
        val modifiers = parsed.activeModifiers
        if (modifiers.isEmpty()) return

        // 1. Proiezioni cross-ramo per modificatori alimentari (surgelati, in scatola, secchi, fresco)
        val projectionModifiers = modifiers.filter {
            it == ContextModifierKind.FROZEN ||
                it == ContextModifierKind.CANNED_OR_JARRED ||
                it == ContextModifierKind.DRIED ||
                it == ContextModifierKind.FRESH
        }
        if (projectionModifiers.isNotEmpty()) {
            val snapshotCandidates = scores.values.toList()
            for (candidate in snapshotCandidates) {
                val base = maxOf(candidate.lexiconScore, candidate.catalogScore, candidate.taxonomyScore)
                if (base < 0.45) continue
                val node = catalog.level3ById[candidate.level3Id] ?: continue
                val traits = SemanticCategoryLexicon.level3TraitsByName[node.l3Norm] ?: continue

                for (modifier in projectionModifiers) {
                    val targetName = SemanticCategoryLexicon.projectedLevel3Name(
                        traits = traits,
                        modifier = modifier,
                        queryTokens = parsed.contentTokens,
                    ) ?: continue
                    val targetNodes = catalog.level3ByNormalizedName[SemanticCategoryLexicon.normalizeKey(targetName)]
                        ?: continue
                    for (targetNode in targetNodes) {
                        if (targetNode.level3.id == node.level3.id) continue
                        val targetAcc = acc(targetNode.level3.id)
                        val projected = (base * 0.65 + CONTEXT_BOOST).coerceAtMost(0.95)
                        if (projected > targetAcc.contextScore) {
                            targetAcc.contextScore = projected
                            targetAcc.hasContextProjection = true
                        }
                    }
                }
            }
        }

        // 2. Boost e penalità per reparto/stato
        for (candidate in scores.values) {
            val node = catalog.level3ById[candidate.level3Id] ?: continue
            val isFoodBranch = node.l1Norm in SemanticCategoryLexicon.FOOD_LEVEL1_NAMES
            val isFrozenBranch = node.l1Norm == SemanticCategoryLexicon.FROZEN_LEVEL1_NAME
            val isCannedBranch = node.l2Norm == SemanticCategoryLexicon.CONSERVE_LEVEL2_NAME ||
                node.l3Norm in CANNED_EXTRA_L3_NAMES
            val isDriedBranch = node.l3Norm in DRIED_L3_NAMES
            val isFreshBranch = node.l1Norm == SemanticCategoryLexicon.ORTOFRUTTA_LEVEL1_NAME ||
                node.l3Norm in FRESH_EXTRA_L3_NAMES
            val hasBaseSignal = maxOf(candidate.lexiconScore, candidate.catalogScore, candidate.taxonomyScore) > 0.0

            if (ContextModifierKind.NON_FOOD_CLEANING in modifiers) {
                if (node.l1Norm in SemanticCategoryLexicon.NON_FOOD_CLEANING_LEVEL1_NAMES && hasBaseSignal) {
                    candidate.contextScore = maxOf(candidate.contextScore, CONTEXT_BOOST)
                } else if (isFoodBranch) {
                    candidate.contextPenalty -= 0.55
                }
            }

            if (ContextModifierKind.NON_FOOD_PERSONAL in modifiers) {
                if (node.l1Norm in SemanticCategoryLexicon.NON_FOOD_PERSONAL_LEVEL1_NAMES && hasBaseSignal) {
                    candidate.contextScore = maxOf(candidate.contextScore, CONTEXT_BOOST)
                } else if (isFoodBranch) {
                    candidate.contextPenalty -= 0.55
                }
            }

            if (ContextModifierKind.NON_FOOD_HOME in modifiers) {
                if (node.l1Norm in SemanticCategoryLexicon.NON_FOOD_HOME_LEVEL1_NAMES && hasBaseSignal) {
                    candidate.contextScore = maxOf(candidate.contextScore, CONTEXT_BOOST)
                } else if (isFoodBranch) {
                    candidate.contextPenalty -= 0.55
                }
            }

            if (ContextModifierKind.PET in modifiers) {
                if (node.l1Norm == SemanticCategoryLexicon.PET_LEVEL1_NAME && hasBaseSignal) {
                    candidate.contextScore = maxOf(candidate.contextScore, CONTEXT_BOOST)
                } else if (isFoodBranch) {
                    candidate.contextPenalty -= 0.55
                }
            }

            if (ContextModifierKind.BABY in modifiers) {
                if (node.l1Norm == SemanticCategoryLexicon.BABY_LEVEL1_NAME && hasBaseSignal) {
                    candidate.contextScore = maxOf(candidate.contextScore, CONTEXT_BOOST)
                } else if (isFoodBranch || node.l1Norm in SemanticCategoryLexicon.NON_FOOD_PERSONAL_LEVEL1_NAMES) {
                    candidate.contextPenalty -= CONTEXT_PENALTY
                }
            }

            if (ContextModifierKind.FROZEN in modifiers) {
                if (isFrozenBranch && (hasBaseSignal || candidate.hasContextProjection)) {
                    candidate.contextScore = maxOf(candidate.contextScore, CONTEXT_BOOST)
                } else if (isFoodBranch && !isFrozenBranch) {
                    candidate.contextPenalty -= 0.35
                }
            }

            if (ContextModifierKind.CANNED_OR_JARRED in modifiers) {
                if (isCannedBranch && (hasBaseSignal || candidate.hasContextProjection)) {
                    candidate.contextScore = maxOf(candidate.contextScore, CONTEXT_BOOST)
                } else if (isFreshBranch || isFrozenBranch || node.l3Norm == "legumi secchi") {
                    candidate.contextPenalty -= 0.35
                }
            }

            if (ContextModifierKind.DRIED in modifiers) {
                if (isDriedBranch && (hasBaseSignal || candidate.hasContextProjection)) {
                    candidate.contextScore = maxOf(candidate.contextScore, CONTEXT_BOOST)
                } else if (isFreshBranch || isFrozenBranch || isCannedBranch) {
                    candidate.contextPenalty -= 0.35
                }
            }

            if (ContextModifierKind.FRESH in modifiers) {
                if (isFreshBranch && (hasBaseSignal || candidate.hasContextProjection)) {
                    candidate.contextScore = maxOf(candidate.contextScore, 0.25)
                } else if (isFrozenBranch || isCannedBranch || isDriedBranch || node.l3Norm == "pasta secca") {
                    candidate.contextPenalty -= 0.35
                }
            }
        }
    }

    private fun applyHint(
        hint: String,
        catalog: IndexedCatalog,
        scores: MutableMap<Long, CandidateScore>,
        acc: (Long) -> CandidateScore,
    ) {
        val cleanedHint = SemanticCategoryLexicon.stripHintPrefixes(hint)
        if (cleanedHint.isEmpty()) return

        val hintParsed = SemanticCategoryLexicon.parseQuery(cleanedHint)
        val hintTokens = hintParsed.contentTokens
        val hintInflections = hintTokens.map { SemanticCategoryLexicon.inflectionKeys(it) }
        val cleanedHintInflections = SemanticCategoryLexicon.inflectionKeys(cleanedHint)
        val hintModifiers = hintParsed.activeModifiers

        // 1. Controlla match diretto dell'indizio sui rami L3 / L2 / L1:
        //    exact/full L3 > exact/full L2 > exact/primary L1 > subset/partial L2 > subset L1
        val exactFullL3Ids = mutableSetOf<Long>()
        val exactFullL2Nodes = mutableListOf<Level3Node>()
        val exactPrimaryL1Nodes = mutableListOf<Level3Node>()
        val subsetL2Nodes = mutableListOf<Level3Node>()
        val partialL2Nodes = mutableListOf<Level3Node>()
        val subsetL1Nodes = mutableListOf<Level3Node>()

        for (node in catalog.level3Nodes) {
            val l3Overlap = if (hintTokens.isNotEmpty() && node.l3Tokens.isNotEmpty()) {
                countTokenOverlap(hintTokens, hintInflections, node.l3Tokens, node.l3Inflections)
            } else {
                0
            }
            val l2Overlap = if (hintTokens.isNotEmpty() && node.l2Tokens.isNotEmpty()) {
                countTokenOverlap(hintTokens, hintInflections, node.l2Tokens, node.l2Inflections)
            } else {
                0
            }
            val l1Overlap = if (hintTokens.isNotEmpty() && node.l1Tokens.isNotEmpty()) {
                countTokenOverlap(hintTokens, hintInflections, node.l1Tokens, node.l1Inflections)
            } else {
                0
            }

            val isFrozenNode = node.l1Norm == SemanticCategoryLexicon.FROZEN_LEVEL1_NAME
            val isCannedOrDriedNode = node.l2Norm == SemanticCategoryLexicon.CONSERVE_LEVEL2_NAME ||
                node.l3Norm in DRIED_L3_NAMES ||
                node.l3Norm == "pasta secca"
            val hasFreshConflict = ContextModifierKind.FRESH in hintModifiers &&
                (isFrozenNode || isCannedOrDriedNode)

            val isExactOrFullL3 = cleanedHint == node.l3Norm ||
                node.l3Norm in cleanedHintInflections ||
                (!hasFreshConflict &&
                    hintTokens.isNotEmpty() &&
                    node.l3Tokens.isNotEmpty() &&
                    hintTokens.size == node.l3Tokens.size &&
                    l3Overlap == node.l3Tokens.size)
            if (isExactOrFullL3) {
                exactFullL3Ids += node.level3.id
                continue
            }

            val isExactOrFullL2 = cleanedHint == node.l2Norm ||
                node.l2Norm in cleanedHintInflections ||
                (!hasFreshConflict &&
                    hintTokens.isNotEmpty() &&
                    node.l2Tokens.isNotEmpty() &&
                    hintTokens.size == node.l2Tokens.size &&
                    l2Overlap == node.l2Tokens.size)
            if (isExactOrFullL2) {
                exactFullL2Nodes += node
                continue
            }

            val isExactOrPrimaryL1 = cleanedHint == node.l1Norm ||
                node.l1Norm in cleanedHintInflections ||
                (!hasFreshConflict &&
                    hintTokens.isNotEmpty() &&
                    node.l1Tokens.isNotEmpty() &&
                    ((l1Overlap == node.l1Tokens.size && hintTokens.size == node.l1Tokens.size) ||
                        (l1Overlap == hintTokens.size &&
                            (hintTokens.first() == node.l1Tokens.firstOrNull() ||
                                node.l1Tokens.firstOrNull() in hintInflections.first() ||
                                hintTokens.size >= 2))))
            if (isExactOrPrimaryL1) {
                exactPrimaryL1Nodes += node
            }

            if (!hasFreshConflict && hintTokens.isNotEmpty()) {
                if (node.l2Tokens.isNotEmpty() && l2Overlap > 0) {
                    if (l2Overlap == node.l2Tokens.size) {
                        subsetL2Nodes += node
                    } else if (l2Overlap == hintTokens.size) {
                        partialL2Nodes += node
                    }
                }
                if (node.l1Tokens.isNotEmpty() && l1Overlap == node.l1Tokens.size) {
                    subsetL1Nodes += node
                }
            }
        }

        val branchL3s: Set<Long> = when {
            exactFullL3Ids.isNotEmpty() -> exactFullL3Ids
            exactFullL2Nodes.isNotEmpty() -> exactFullL2Nodes.map { it.level3.id }.toSet()
            exactPrimaryL1Nodes.isNotEmpty() -> exactPrimaryL1Nodes.map { it.level3.id }.toSet()
            subsetL2Nodes.isNotEmpty() -> subsetL2Nodes.map { it.level3.id }.toSet()
            partialL2Nodes.isNotEmpty() -> partialL2Nodes.map { it.level3.id }.toSet()
            subsetL1Nodes.isNotEmpty() -> subsetL1Nodes.map { it.level3.id }.toSet()
            else -> emptySet()
        }

        if (branchL3s.isNotEmpty()) {
            for (candidate in scores.values) {
                if (candidate.level3Id !in branchL3s) {
                    candidate.contextPenalty -= 0.55
                }
            }

            if (exactFullL3Ids.isNotEmpty()) {
                for (l3Id in exactFullL3Ids) {
                    val candidate = acc(l3Id)
                    candidate.taxonomyScore = maxOf(candidate.taxonomyScore, 0.65)
                    candidate.contextScore = maxOf(candidate.contextScore, 0.40)
                    candidate.hasHintBoost = true
                }
                return
            }

            // Se qualche L3 nel ramo ha già segnale dal prodotto, potenzialo
            val candidatesInBranch = branchL3s.mapNotNull { scores[it] }
                .filter {
                    it.rawTotal() >= 0.25 &&
                        (it.hasContextProjection ||
                            maxOf(it.lexiconScore, it.catalogScore) >= 0.25 ||
                            it.taxonomyScore >= 0.65)
                }

            if (candidatesInBranch.isNotEmpty()) {
                for (candidate in candidatesInBranch) {
                    candidate.contextScore = maxOf(candidate.contextScore, 0.40)
                    candidate.hasHintBoost = true
                }
            } else {
                // Nessun segnale prodotto nel ramo: scegli L3 coerente col modificatore fresco, poi "Altr*" o più popolato
                val preferFresh = ContextModifierKind.FRESH in hintModifiers
                val branchNodes = branchL3s.mapNotNull { catalog.level3ById[it] }
                val fallbackNode = branchNodes
                    .sortedWith(
                        compareByDescending<Level3Node> {
                            preferFresh &&
                                (it.l1Norm == SemanticCategoryLexicon.ORTOFRUTTA_LEVEL1_NAME ||
                                    it.l3Norm in FRESH_EXTRA_L3_NAMES)
                        }
                            .thenByDescending { it.isGenericCatchAll }
                            .thenByDescending { it.productCount }
                            .thenBy { it.level2.sortOrder }
                            .thenBy { it.level3.sortOrder }
                            .thenBy { it.level3.id },
                    )
                    .firstOrNull()
                if (fallbackNode != null) {
                    val candidate = acc(fallbackNode.level3.id)
                    candidate.taxonomyScore = maxOf(candidate.taxonomyScore, 0.62)
                    candidate.contextScore = maxOf(candidate.contextScore, 0.40)
                    candidate.hasHintBoost = true
                }
            }
            return
        }

        // 2. Indizio tipo "simile ai piselli" -> risolvi tramite lessico/catalogo/contesto sull'indizio
        if (hintTokens.isNotEmpty()) {
            val hintLexiconScores = HashMap<Long, CandidateScore>()
            fun hintAcc(id: Long): CandidateScore = hintLexiconScores.getOrPut(id) { CandidateScore(id) }
            val dummyResolved = mutableSetOf<String>()
            val dummyConsumed = mutableSetOf<String>()
            val dummyMap = mutableMapOf<String, MutableSet<Long>>()

            scoreMultiWordLexicon(hintParsed, catalog, ::hintAcc, dummyResolved, dummyConsumed, dummyMap)
            val hintHeadSelfContained = scoreSingleWordLexicon(
                parsed = hintParsed,
                catalog = catalog,
                consumedByMultiLexicon = dummyConsumed,
                multiLexiconTargetByToken = dummyMap,
                tokensResolvedByLexicon = dummyResolved,
                acc = ::hintAcc,
            )
            scoreCatalogProducts(
                parsed = hintParsed,
                catalog = catalog,
                tokensResolvedByLexicon = dummyResolved,
                consumedByMultiLexicon = dummyConsumed,
                headResolvedSelfContained = hintHeadSelfContained,
                acc = ::hintAcc,
            )
            applyContextModifiers(
                parsed = hintParsed,
                catalog = catalog,
                scores = hintLexiconScores,
                acc = ::hintAcc,
            )

            for (hintCand in hintLexiconScores.values) {
                val hintRaw = hintCand.rawTotal()
                if (hintRaw < 0.45) continue
                val candidate = acc(hintCand.level3Id)
                if (hintCand.hasContextProjection) {
                    candidate.hasContextProjection = true
                    candidate.contextScore = maxOf(candidate.contextScore, hintRaw.coerceAtLeast(0.75))
                } else {
                    candidate.catalogScore = maxOf(candidate.catalogScore, (hintRaw * 0.90).coerceAtLeast(0.55))
                    if (hintCand.contextPenalty >= 0.0) {
                        candidate.contextScore = maxOf(candidate.contextScore, 0.20)
                    } else if (candidate.contextPenalty == 0.0) {
                        candidate.contextPenalty = hintCand.contextPenalty
                    }
                }
            }
        }
    }

    private fun countTokenOverlap(
        queryTokens: List<String>,
        queryInflections: List<Set<String>>,
        targetTokens: List<String>,
        targetInflections: List<Set<String>>,
    ): Int {
        var matches = 0
        for (qi in queryTokens.indices) {
            val qt = queryTokens[qi]
            val qInf = queryInflections[qi]
            val matched = targetTokens.indices.any { ti ->
                qt == targetTokens[ti] || qInf.any { it in targetInflections[ti] } || targetInflections[ti].any { it in qInf }
            }
            if (matched) matches++
        }
        return matches
    }

    private fun confidenceForScore(score: Double): SuggestionConfidence = when {
        score >= HIGH_CONFIDENCE_THRESHOLD -> SuggestionConfidence.HIGH
        score >= MEDIUM_CONFIDENCE_THRESHOLD -> SuggestionConfidence.MEDIUM
        else -> SuggestionConfidence.LOW
    }

    private fun pickReason(
        candidate: CandidateScore,
        parsedModifiers: Set<ContextModifierKind>,
        isIceCreamQuery: Boolean,
    ): SuggestionReason {
        val baseSignal = maxOf(candidate.lexiconScore, candidate.catalogScore, candidate.taxonomyScore)
        val hasShiftModifier = !candidate.hasHintBoost &&
            candidate.contextScore >= CONTEXT_BOOST &&
            parsedModifiers.any {
                it == ContextModifierKind.FROZEN ||
                    it == ContextModifierKind.CANNED_OR_JARRED ||
                    it == ContextModifierKind.DRIED
            } &&
            !isIceCreamQuery

        return when {
            candidate.hasContextProjection ||
                hasShiftModifier ||
                (candidate.contextScore >= CONTEXT_BOOST && candidate.contextScore >= baseSignal) ->
                SuggestionReason.CONTEXT_MODIFIER

            candidate.hasHintBoost && candidate.taxonomyScore >= baseSignal ->
                SuggestionReason.TAXONOMY_NAME_MATCH

            candidate.userHistoryScore > 0.0 &&
                (candidate.userHistoryScore >= baseSignal ||
                    (candidate.hasUserDefinedMatch && candidate.catalogScore >= candidate.lexiconScore && candidate.catalogScore >= candidate.taxonomyScore)) ->
                SuggestionReason.USER_HISTORY_OR_RULE

            candidate.lexiconScore >= candidate.catalogScore &&
                candidate.lexiconScore >= candidate.taxonomyScore ->
                SuggestionReason.SEMANTIC_LEXICON

            candidate.catalogScore >= candidate.taxonomyScore ->
                SuggestionReason.CATALOG_PRODUCT_MATCH

            else -> SuggestionReason.TAXONOMY_NAME_MATCH
        }
    }

    private suspend fun loadIndexedCatalog(): IndexedCatalog {
        val taxonomy = catalogRepository.getTaxonomy().first()
        val products = catalogRepository.getAllProducts()
        val synonyms = catalogRepository.getSynonymsByProductId()
        val rules = learnedRulesRepository?.getAll()?.first().orEmpty()

        val existing = cachedCatalog
        if (existing != null &&
            existing.taxonomy == taxonomy &&
            existing.productsRaw == products &&
            existing.synonymsRaw == synonyms &&
            existing.rulesRaw == rules
        ) {
            return existing
        }

        val built = buildIndexedCatalog(taxonomy, products, synonyms, rules)
        cachedCatalog = built
        return built
    }

    private fun buildIndexedCatalog(
        taxonomy: List<TaxonomyLevel>,
        products: List<CanonicalProduct>,
        synonyms: Map<Long, List<String>>,
        rules: List<LearnedRule>,
    ): IndexedCatalog {
        val level1ById = taxonomy.filterIsInstance<TaxonomyLevel.Level1>().associateBy { it.id }
        val level2ById = taxonomy.filterIsInstance<TaxonomyLevel.Level2>().associateBy { it.id }
        val level3List = taxonomy.filterIsInstance<TaxonomyLevel.Level3>()

        val productCountsByL3 = products.groupingBy { it.level3Id }.eachCount()

        val level3Nodes = level3List.mapNotNull { l3 ->
            val l2 = level2ById[l3.level2Id] ?: return@mapNotNull null
            val l1 = level1ById[l2.level1Id] ?: return@mapNotNull null
            val l3Norm = SemanticCategoryLexicon.normalizeKey(l3.name)
            val l2Norm = SemanticCategoryLexicon.normalizeKey(l2.name)
            val l1Norm = SemanticCategoryLexicon.normalizeKey(l1.name)
            val l3Tokens = tokenizeTaxonomyLabel(l3Norm)
            val l2Tokens = tokenizeTaxonomyLabel(l2Norm)
            val l1Tokens = tokenizeTaxonomyLabel(l1Norm)
            val isGenericCatchAll = l3Norm.startsWith("altr") ||
                l3Norm.contains("non specificat") ||
                l3Norm.contains("da definire")
            Level3Node(
                level1 = l1,
                level2 = l2,
                level3 = l3,
                l1Norm = l1Norm,
                l2Norm = l2Norm,
                l3Norm = l3Norm,
                l1Tokens = l1Tokens,
                l2Tokens = l2Tokens,
                l3Tokens = l3Tokens,
                l1Inflections = l1Tokens.map { SemanticCategoryLexicon.inflectionKeys(it) },
                l2Inflections = l2Tokens.map { SemanticCategoryLexicon.inflectionKeys(it) },
                l3Inflections = l3Tokens.map { SemanticCategoryLexicon.inflectionKeys(it) },
                isGenericCatchAll = isGenericCatchAll,
                productCount = productCountsByL3[l3.id] ?: 0,
            )
        }

        val level3ById = level3Nodes.associateBy { it.level3.id }
        val level3ByNormalizedName = level3Nodes.groupBy { it.l3Norm }

        val examplesByLevel3Id = products
            .groupBy { it.level3Id }
            .mapValues { (_, list) ->
                list.sortedWith(
                    compareBy<CanonicalProduct> { it.isUserDefined }
                        .thenBy { it.name.trim().length }
                        .thenBy { ProductNameNormalizer.normalize(it.name) }
                        .thenBy { it.name },
                )
                    .map { it.name.trim() }
                    .filter { it.isNotEmpty() }
                    .distinctBy { ProductNameNormalizer.normalize(it) }
            }

        val indexedProducts = products.mapNotNull { product ->
            if (!level3ById.containsKey(product.level3Id)) return@mapNotNull null
            val parsedName = SemanticCategoryLexicon.parseQuery(product.name)
            val nameTokens = parsedName.contentTokens
            val rawSyns = synonyms[product.id].orEmpty()
            val seenSynPhrases = HashSet<String>()
            seenSynPhrases += parsedName.normalizedPhrase
            val cleanedSynonyms = rawSyns.mapNotNull { rawTerm ->
                if (SemanticCategoryLexicon.isDanglingSynonym(rawTerm)) return@mapNotNull null
                val parsedSyn = SemanticCategoryLexicon.parseQuery(rawTerm)
                if (parsedSyn.contentTokens.isEmpty()) return@mapNotNull null
                val synKey = parsedSyn.contentTokens.joinToString(" ")
                if (!seenSynPhrases.add(synKey)) return@mapNotNull null
                IndexedPhrase(
                    phrase = parsedSyn.normalizedPhrase,
                    tokens = parsedSyn.contentTokens,
                    inflections = parsedSyn.contentTokens.map { SemanticCategoryLexicon.inflectionKeys(it) },
                    dimStems = parsedSyn.contentTokens.map { SemanticCategoryLexicon.diminutiveStem(it) },
                )
            }
            IndexedProduct(
                product = product,
                normalizedName = parsedName.normalizedPhrase,
                tokens = nameTokens,
                inflections = nameTokens.map { SemanticCategoryLexicon.inflectionKeys(it) },
                dimStems = nameTokens.map { SemanticCategoryLexicon.diminutiveStem(it) },
                synonyms = cleanedSynonyms,
            )
        }

        return IndexedCatalog(
            taxonomy = taxonomy,
            productsRaw = products,
            synonymsRaw = synonyms,
            rulesRaw = rules,
            level3Nodes = level3Nodes,
            level3ById = level3ById,
            level3ByNormalizedName = level3ByNormalizedName,
            examplesByLevel3Id = examplesByLevel3Id,
            products = indexedProducts,
            activeRules = rules.filter { it.isActive },
        )
    }

    private fun tokenizeTaxonomyLabel(normalized: String): List<String> =
        normalized.split(' ')
            .filter { token ->
                token.length >= 2 && token !in TAXONOMY_NOISE_WORDS
            }

    private class CandidateScore(val level3Id: Long) {
        var lexiconScore: Double = 0.0
        var catalogScore: Double = 0.0
        var taxonomyScore: Double = 0.0
        var contextScore: Double = 0.0
        var userHistoryScore: Double = 0.0
        var contextPenalty: Double = 0.0
        var hasExactLexiconHit: Boolean = false
        var hasExactCatalogHit: Boolean = false
        var hasContextProjection: Boolean = false
        var hasHintBoost: Boolean = false
        var hasUserDefinedMatch: Boolean = false

        fun rawTotal(): Double {
            val base = maxOf(lexiconScore, catalogScore, taxonomyScore)
            val secondarySum = (lexiconScore + catalogScore + taxonomyScore - base).coerceAtLeast(0.0)
            val corroboration = (secondarySum * 0.08).coerceAtMost(0.10)
            return base + corroboration + contextScore + userHistoryScore + contextPenalty
        }
    }

    private data class ScoredCandidate(
        val node: Level3Node,
        val candidate: CandidateScore,
        val rawScore: Double,
    )

    private data class Level3Node(
        val level1: TaxonomyLevel.Level1,
        val level2: TaxonomyLevel.Level2,
        val level3: TaxonomyLevel.Level3,
        val l1Norm: String,
        val l2Norm: String,
        val l3Norm: String,
        val l1Tokens: List<String>,
        val l2Tokens: List<String>,
        val l3Tokens: List<String>,
        val l1Inflections: List<Set<String>>,
        val l2Inflections: List<Set<String>>,
        val l3Inflections: List<Set<String>>,
        val isGenericCatchAll: Boolean,
        val productCount: Int,
    )

    private data class IndexedPhrase(
        val phrase: String,
        val tokens: List<String>,
        val inflections: List<Set<String>>,
        val dimStems: List<String?>,
    )

    private data class IndexedProduct(
        val product: CanonicalProduct,
        val normalizedName: String,
        val tokens: List<String>,
        val inflections: List<Set<String>>,
        val dimStems: List<String?>,
        val synonyms: List<IndexedPhrase>,
    )

    private data class IndexedCatalog(
        val taxonomy: List<TaxonomyLevel>,
        val productsRaw: List<CanonicalProduct>,
        val synonymsRaw: Map<Long, List<String>>,
        val rulesRaw: List<LearnedRule>,
        val level3Nodes: List<Level3Node>,
        val level3ById: Map<Long, Level3Node>,
        val level3ByNormalizedName: Map<String, List<Level3Node>>,
        val examplesByLevel3Id: Map<Long, List<String>>,
        val products: List<IndexedProduct>,
        val activeRules: List<LearnedRule>,
    )

    companion object {
        const val HIGH_CONFIDENCE_THRESHOLD = 0.72
        const val MEDIUM_CONFIDENCE_THRESHOLD = 0.45
        const val MAX_SUGGESTIONS = 3
        const val MAX_EXAMPLES = 3
        const val DEFAULT_SIMILAR_LIMIT = 8

        private const val MIN_SIMILAR_QUERY_LENGTH = 2
        private const val MIN_RELEVANCE_THRESHOLD = 0.25
        private const val MULTI_WORD_EXACT_WEIGHT = 0.93
        private const val CONTEXT_BOOST = 0.35
        private const val CONTEXT_PENALTY = 0.25
        private const val USER_HISTORY_BONUS = 0.05

        private val WHITESPACE_REGEX = Regex("\\s+")

        private val STATE_MODIFIER_TOKENS = setOf(
            "fresco", "fresca", "freschi", "fresche",
            "surgelato", "surgelati", "surgelata", "surgelate",
            "congelato", "congelati", "congelata", "congelate",
            "freezer",
            "secco", "secca", "secchi", "secche",
            "essiccato", "essiccati", "essiccata", "essiccate",
            "disidratato", "disidratati", "disidratata", "disidratate",
            "scatola", "barattolo", "lattina", "vetro",
            "salamoia", "naturale", "conservato", "conservati", "conservata", "conservate",
            "sottolio", "sottoli", "sottaceto",
            "sciroppato", "sciroppati", "sciroppata", "sciroppate",
        )

        private val TAXONOMY_NOISE_WORDS = setOf(
            "di", "da", "del", "della", "dei", "delle", "al", "alla", "con", "per",
            "in", "ed", "ad", "altri", "altra", "altro", "altre", "non", "specificate",
            "specificati", "prodotti", "accessori", "articoli", "varie",
            "fresco", "fresca", "freschi", "fresche",
            "surgelato", "surgelati", "surgelata", "surgelate",
            "secco", "secca", "secchi", "secche",
            "scatola", "barattolo", "lattina", "vetro",
            "pronti", "pronta", "vegetali", "alimentari", "classificare",
        )

        private val CANNED_EXTRA_L3_NAMES = setOf(
            SemanticCategoryLexicon.normalizeKey("Pesce in scatola o in vaso"),
            SemanticCategoryLexicon.normalizeKey("Carni in scatola e paté"),
        )

        private val DRIED_L3_NAMES = setOf(
            SemanticCategoryLexicon.normalizeKey("Legumi secchi"),
            SemanticCategoryLexicon.normalizeKey("Frutta essiccata e disidratata"),
            SemanticCategoryLexicon.normalizeKey("Spezie, erbe secche e miscele"),
            SemanticCategoryLexicon.normalizeKey("Pesce salato ed essiccato"),
            SemanticCategoryLexicon.normalizeKey("Surrogati e proteine vegetali secche"),
            SemanticCategoryLexicon.normalizeKey("Verdure conservate, sott'oli e sottaceti"),
        )

        private val FRESH_EXTRA_L3_NAMES = setOf(
            SemanticCategoryLexicon.normalizeKey("Latte fresco"),
            SemanticCategoryLexicon.normalizeKey("Pasta fresca non ripiena"),
            SemanticCategoryLexicon.normalizeKey("Pasta fresca ripiena"),
            SemanticCategoryLexicon.normalizeKey("Gnocchi freschi"),
            SemanticCategoryLexicon.normalizeKey("Ricotta e altri formaggi freschi"),
            SemanticCategoryLexicon.normalizeKey("Mozzarella, burrata e fiordilatte"),
            SemanticCategoryLexicon.normalizeKey("Pesce azzurro"),
            SemanticCategoryLexicon.normalizeKey("Tonno e pesce spada"),
            SemanticCategoryLexicon.normalizeKey("Salmone e trota"),
            SemanticCategoryLexicon.normalizeKey("Merluzzo e nasello"),
            SemanticCategoryLexicon.normalizeKey("Orata, branzino e altri pesci"),
            SemanticCategoryLexicon.normalizeKey("Cozze, vongole e altri bivalvi"),
            SemanticCategoryLexicon.normalizeKey("Polpo, seppie e calamari"),
            SemanticCategoryLexicon.normalizeKey("Gamberi e mazzancolle"),
            SemanticCategoryLexicon.normalizeKey("Scampi, granchi e astici"),
            SemanticCategoryLexicon.normalizeKey("Surimi e preparati ittici freschi"),
            SemanticCategoryLexicon.normalizeKey("Tagli di manzo"),
            SemanticCategoryLexicon.normalizeKey("Tagli di vitello"),
            SemanticCategoryLexicon.normalizeKey("Frattaglie bovine"),
            SemanticCategoryLexicon.normalizeKey("Tagli di maiale"),
            SemanticCategoryLexicon.normalizeKey("Frattaglie suine"),
            SemanticCategoryLexicon.normalizeKey("Pollo"),
            SemanticCategoryLexicon.normalizeKey("Tacchino"),
            SemanticCategoryLexicon.normalizeKey("Anatra, oca e altro pollame"),
            SemanticCategoryLexicon.normalizeKey("Coniglio"),
            SemanticCategoryLexicon.normalizeKey("Agnello e ovino"),
            SemanticCategoryLexicon.normalizeKey("Capretto e caprino"),
            SemanticCategoryLexicon.normalizeKey("Selvaggina"),
            SemanticCategoryLexicon.normalizeKey("Equino e altre carni"),
            SemanticCategoryLexicon.normalizeKey("Carne macinata"),
            SemanticCategoryLexicon.normalizeKey("Hamburger e polpette"),
            SemanticCategoryLexicon.normalizeKey("Salsicce fresche"),
            SemanticCategoryLexicon.normalizeKey("Spiedini e involtini"),
            SemanticCategoryLexicon.normalizeKey("Carni marinate e impanate"),
            SemanticCategoryLexicon.normalizeKey("Pane in pagnotta e filoni"),
            SemanticCategoryLexicon.normalizeKey("Panini e rosette"),
            SemanticCategoryLexicon.normalizeKey("Focacce e schiacciate"),
            SemanticCategoryLexicon.normalizeKey("Pizza e basi precotte"),
            SemanticCategoryLexicon.normalizeKey("Cornetti e brioche"),
            SemanticCategoryLexicon.normalizeKey("Pasticceria fresca e mignon"),
            SemanticCategoryLexicon.normalizeKey("Torte e crostate"),
            SemanticCategoryLexicon.normalizeKey("Uova in guscio"),
            SemanticCategoryLexicon.normalizeKey("Albumi, tuorli e uova liquide"),
        )
    }
}
