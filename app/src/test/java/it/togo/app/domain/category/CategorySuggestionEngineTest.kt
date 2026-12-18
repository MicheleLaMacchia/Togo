package it.togo.app.domain.category

import it.togo.app.acceptance.SqliteCatalogRepository
import it.togo.app.domain.model.CanonicalProduct
import it.togo.app.domain.model.LearnedRule
import it.togo.app.domain.model.SuggestionConfidence
import it.togo.app.domain.model.SuggestionReason
import it.togo.app.domain.model.TaxonomyLevel
import it.togo.app.domain.repository.CatalogRepository
import it.togo.app.domain.repository.LearnedRulesRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CategorySuggestionEngineTest {

    // =========================================================================
    // Test su catalog.db reale (SqliteCatalogRepository)
    // =========================================================================

    @Test
    fun `every target level3 name in SemanticCategoryLexicon exists in real catalog db`() = runBlocking {
        SqliteCatalogRepository.open().use { repo ->
            val taxonomy = repo.getTaxonomy().first()
            val realL3Names = taxonomy
                .filterIsInstance<TaxonomyLevel.Level3>()
                .map { SemanticCategoryLexicon.normalizeKey(it.name) }
                .toSet()

            val missingEntries = SemanticCategoryLexicon.entries
                .map { it.targetLevel3Name }
                .distinct()
                .filter { SemanticCategoryLexicon.normalizeKey(it) !in realL3Names }

            assertTrue(
                "Target L3 del lessico assenti da catalog.db: $missingEntries",
                missingEntries.isEmpty(),
            )
            assertTrue(
                "Alimentari da classificare deve esistere",
                SemanticCategoryLexicon.normalizeKey(SemanticCategoryLexicon.FOOD_UNCLASSIFIED_LEVEL3_NAME) in realL3Names,
            )
            assertTrue(
                "Non alimentari da classificare deve esistere",
                SemanticCategoryLexicon.normalizeKey(SemanticCategoryLexicon.NON_FOOD_UNCLASSIFIED_LEVEL3_NAME) in realL3Names,
            )
        }
    }

    @Test
    fun `matrice obbligatoria su catalog db reale - falsi amici e modificatori`() = runBlocking {
        SqliteCatalogRepository.open().use { repo ->
            val engine = CategorySuggestionEngine(repo)

            // 1. Prodotto fresco non in catalogo (falso amico: fagiolini != fagioli secchi)
            val fagiolini = engine.suggest("fagiolini")
            assertEquals(SuggestionConfidence.HIGH, fagiolini.topConfidence)
            val topFagiolini = fagiolini.suggestions.first()
            assertEquals("Ortofrutta", topFagiolini.level1Name)
            assertEquals("Ortaggi freschi", topFagiolini.level2Name)
            assertEquals("Legumi freschi", topFagiolini.level3Name)
            assertEquals(listOf("Fave fresche", "Piselli freschi"), topFagiolini.exampleProducts)

            // Varianti semantiche Legumi freschi
            assertEquals("Legumi freschi", engine.suggest("taccole").suggestions.first().level3Name)
            assertEquals("Legumi freschi", engine.suggest("cornetti").suggestions.first().level3Name)
            assertEquals("Cornetti e brioche", engine.suggest("cornetto").suggestions.first().level3Name)
            assertEquals("Cornetti e brioche", engine.suggest("cornetto alla crema").suggestions.first().level3Name)
            assertEquals("Legumi freschi", engine.suggest("fagiolo verde").suggestions.first().level3Name)

            // 2. Modificatore surgelato nel nome
            val surgelati = engine.suggest("fagiolini surgelati")
            assertEquals(SuggestionConfidence.HIGH, surgelati.topConfidence)
            assertEquals("Surgelati", surgelati.suggestions.first().level1Name)
            assertEquals("Frutta e verdura surgelate", surgelati.suggestions.first().level2Name)
            assertEquals("Verdure e legumi", surgelati.suggestions.first().level3Name)
            assertEquals(SuggestionReason.CONTEXT_MODIFIER, surgelati.suggestions.first().reason)

            // 3. Modificatore surgelato via hint vocale
            val hintSurgelati = engine.suggest("fagiolini", hint = "surgelati")
            assertEquals(SuggestionConfidence.HIGH, hintSurgelati.topConfidence)
            assertEquals("Surgelati", hintSurgelati.suggestions.first().level1Name)
            assertEquals("Verdure e legumi", hintSurgelati.suggestions.first().level3Name)

            // 4. Modificatore conserva / in scatola
            val scatola = engine.suggest("fagiolini in scatola")
            assertTrue(
                "Confidenza attesa >= MEDIUM per fagiolini in scatola, trovata ${scatola.topConfidence}",
                scatola.topConfidence == SuggestionConfidence.HIGH || scatola.topConfidence == SuggestionConfidence.MEDIUM,
            )
            assertEquals("Dispensa", scatola.suggestions.first().level1Name)
            assertEquals("Conserve e piatti pronti", scatola.suggestions.first().level2Name)
            assertEquals("Legumi in scatola e in vaso", scatola.suggestions.first().level3Name)

            // 5. Modificatore secco
            val secchi = engine.suggest("fagiolini secchi")
            assertTrue(
                "Confidenza attesa >= MEDIUM per fagiolini secchi, trovata ${secchi.topConfidence}",
                secchi.topConfidence == SuggestionConfidence.HIGH || secchi.topConfidence == SuggestionConfidence.MEDIUM,
            )
            assertEquals("Dispensa", secchi.suggestions.first().level1Name)
            assertEquals("Legumi secchi", secchi.suggestions.first().level3Name)

            // 6. Composti: pesto di pistacchio -> Sughi, pesti e salse da cucina
            val pesto = engine.suggest("pesto di pistacchio")
            assertEquals(SuggestionConfidence.HIGH, pesto.topConfidence)
            assertEquals("Dispensa", pesto.suggestions.first().level1Name)
            assertEquals("Oli, condimenti e salse", pesto.suggestions.first().level2Name)
            assertEquals("Sughi, pesti e salse da cucina", pesto.suggestions.first().level3Name)

            // 7. Burrata di bufala -> Mozzarella, burrata e fiordilatte
            val burrata = engine.suggest("burrata di bufala")
            assertEquals(SuggestionConfidence.HIGH, burrata.topConfidence)
            assertEquals("Latte, uova e gastronomia", burrata.suggestions.first().level1Name)
            assertEquals("Formaggi", burrata.suggestions.first().level2Name)
            assertEquals("Mozzarella, burrata e fiordilatte", burrata.suggestions.first().level3Name)

            // Primo sale / robiola fresca -> Ricotta e altri formaggi freschi
            assertEquals("Ricotta e altri formaggi freschi", engine.suggest("primo sale").suggestions.first().level3Name)
            assertEquals("Ricotta e altri formaggi freschi", engine.suggest("robiola fresca").suggestions.first().level3Name)

            // 8. Disambiguazione non-food: detersivo piatti al limone NON deve proporre Agrumi/Ortofrutta
            val detersivo = engine.suggest("detersivo piatti al limone")
            assertEquals(SuggestionConfidence.HIGH, detersivo.topConfidence)
            assertEquals("Pulizia e consumabili casa", detersivo.suggestions.first().level1Name)
            assertEquals("Piatti e lavastoviglie", detersivo.suggestions.first().level2Name)
            assertEquals("Detersivi per piatti a mano", detersivo.suggestions.first().level3Name)
            assertFalse(
                "Ortofrutta/Agrumi non deve comparire nei suggerimenti per detersivo",
                detersivo.suggestions.any { it.level1Name == "Ortofrutta" },
            )

            // 9. Stringa ignota / vuota
            val unknown = engine.suggest("xzqwert123")
            assertEquals(SuggestionConfidence.LOW, unknown.topConfidence)
            assertTrue(unknown.suggestions.isEmpty())

            val empty = engine.suggest("")
            assertEquals(SuggestionConfidence.LOW, empty.topConfidence)
            assertTrue(empty.suggestions.isEmpty())
        }
    }

    @Test
    fun `lessico reale copre famiglie ad alta frequenza composti e modificatori neutri`() = runBlocking {
        SqliteCatalogRepository.open().use { repo ->
            val engine = CategorySuggestionEngine(repo)

            // Frutta a guscio e frutta tropicale/fresca
            assertEquals("Frutta a guscio", engine.suggest("pinoli").suggestions.first().level3Name)
            assertEquals("Frutta a guscio", engine.suggest("pistacchi").suggestions.first().level3Name)
            assertEquals("Frutta a guscio", engine.suggest("anacardi").suggestions.first().level3Name)
            assertEquals("Frutta tropicale ed esotica", engine.suggest("avocado").suggestions.first().level3Name)
            assertEquals("Frutta tropicale ed esotica", engine.suggest("mango").suggestions.first().level3Name)
            assertEquals("Frutta tropicale ed esotica", engine.suggest("papaya").suggestions.first().level3Name)
            assertEquals("Altra frutta fresca", engine.suggest("cachi").suggestions.first().level3Name)

            // Bevande fermentate e vegetali
            assertEquals(
                "Kombucha e bevande fermentate analcoliche",
                engine.suggest("kombucha").suggestions.first().level3Name,
            )
            assertEquals(
                "Kombucha e bevande fermentate analcoliche",
                engine.suggest("kefir d'acqua").suggestions.first().level3Name,
            )
            assertEquals(
                "Bevande di avena e cereali",
                engine.suggest("latte di avena barista").suggestions.first().level3Name,
            )

            // Spalmabili freschi e forno
            assertEquals(
                "Spalmabili freschi, hummus e guacamole",
                engine.suggest("tzatziki").suggestions.first().level3Name,
            )
            assertEquals(
                "Spalmabili freschi, hummus e guacamole",
                engine.suggest("hummus").suggestions.first().level3Name,
            )
            assertEquals(
                "Focacce e schiacciate",
                engine.suggest("focaccia alle olive").suggestions.first().level3Name,
            )
            assertEquals(
                "Pane in pagnotta e filoni",
                engine.suggest("pane ai cereali").suggestions.first().level3Name,
            )

            // Non-food con profumo alimentare e pet food
            val shampoo = engine.suggest("shampoo al cocco")
            assertEquals("Shampoo", shampoo.suggestions.first().level3Name)
            assertFalse(shampoo.suggestions.any { it.level1Name == "Ortofrutta" })

            val petFood = engine.suggest("croccantini al salmone")
            assertEquals("Animali", petFood.suggestions.first().level1Name)
            assertFalse(petFood.suggestions.any { it.level1Name == "Pesce e frutti di mare" })

            // Categorie vuote in catalog.db coperte dal lessico
            assertEquals("Farmaci da registrare in lista", engine.suggest("tachipirina").suggestions.first().level3Name)
            assertEquals("Salviette e fazzoletti personali", engine.suggest("fazzoletti di carta").suggestions.first().level3Name)
            assertEquals("Carni marinate e impanate", engine.suggest("cotoletta").suggestions.first().level3Name)

            // Modificatori dietetici neutri non spostano il reparto
            assertEquals("Legumi freschi", engine.suggest("fagiolini bio").suggestions.first().level3Name)
            assertEquals("Sughi, pesti e salse da cucina", engine.suggest("pesto di pistacchio senza glutine").suggestions.first().level3Name)
            assertEquals("Biscotti e wafer", engine.suggest("biscotti integrali").suggestions.first().level3Name)

            // Invarianti output: max 3, score decrescente, L3 distinti
            val results = engine.suggest("fagiolini")
            assertTrue(results.suggestions.size <= 3)
            assertEquals(results.suggestions.map { it.level3Id }.distinct().size, results.suggestions.size)
            assertEquals(results.suggestions.sortedByDescending { it.score }, results.suggestions)
        }
    }

    @Test
    fun `indizi vocali di reparto e prodotto simile su catalog db reale`() = runBlocking {
        SqliteCatalogRepository.open().use { repo ->
            val engine = CategorySuggestionEngine(repo)

            val fruitHint = engine.suggest("frutto misterioso", hint = "frutta fresca")
            assertTrue(
                fruitHint.topConfidence == SuggestionConfidence.HIGH || fruitHint.topConfidence == SuggestionConfidence.MEDIUM,
            )
            assertEquals("Ortofrutta", fruitHint.suggestions.first().level1Name)
            assertEquals("Frutta fresca", fruitHint.suggestions.first().level2Name)
            assertEquals("Altra frutta fresca", fruitHint.suggestions.first().level3Name)

            val cheeseHint = engine.suggest("formaggio locale", hint = "formaggi")
            assertEquals("Latte, uova e gastronomia", cheeseHint.suggestions.first().level1Name)
            assertEquals("Formaggi", cheeseHint.suggestions.first().level2Name)

            val similarHint = engine.suggest("taccole verdi", hint = "simile ai piselli surgelati")
            assertEquals("Surgelati", similarHint.suggestions.first().level1Name)
            assertEquals("Verdure e legumi", similarHint.suggestions.first().level3Name)
        }
    }

    @Test
    fun `ereditarieta parcheggio classifica dopo esempi L3 e ricerca simili su catalog db reale`() = runBlocking {
        SqliteCatalogRepository.open().use { repo ->
            val engine = CategorySuggestionEngine(repo)

            // Parcheggi risolti dinamicamente per nome (mai ID hardcoded)
            val foodPark = engine.resolveUnclassifiedSuggestion(isFood = true)
            assertNotNull(foodPark)
            assertEquals("Altri acquisti", foodPark!!.level1Name)
            assertEquals("Beni da classificare", foodPark.level2Name)
            assertEquals("Alimentari da classificare", foodPark.level3Name)
            assertEquals(SuggestionConfidence.HIGH, foodPark.confidence)

            val nonFoodPark = engine.resolveUnclassifiedSuggestion(isFood = false)
            assertNotNull(nonFoodPark)
            assertEquals("Altri acquisti", nonFoodPark!!.level1Name)
            assertEquals("Beni da classificare", nonFoodPark.level2Name)
            assertEquals("Non alimentari da classificare", nonFoodPark.level3Name)
            assertEquals(SuggestionConfidence.HIGH, nonFoodPark.confidence)

            // Ricerca simili + ereditarietà
            val similar = engine.searchSimilarProducts("piselli")
            assertTrue(similar.isNotEmpty())
            val freshPeas = similar.first { it.name.equals("Piselli freschi", ignoreCase = true) }
            val inherited = engine.suggestFromProduct(freshPeas)
            assertNotNull(inherited)
            assertEquals("Ortofrutta", inherited!!.level1Name)
            assertEquals("Ortaggi freschi", inherited.level2Name)
            assertEquals("Legumi freschi", inherited.level3Name)
            assertEquals(SuggestionConfidence.HIGH, inherited.confidence)
            assertEquals(listOf("Fave fresche", "Piselli freschi"), inherited.exampleProducts)

            // Esempi L3 max 3
            val pastaLevel3Id = repo.getTaxonomy().first()
                .filterIsInstance<TaxonomyLevel.Level3>()
                .first { it.name == "Pasta secca" }
                .id
            val pastaExamples = engine.examplesForLevel3(pastaLevel3Id)
            assertEquals(3, pastaExamples.size)
        }
    }

    // =========================================================================
    // Test unitari puri su fake e tassonomie parziali
    // =========================================================================

    @Test
    fun `fake CatalogRepository senza nuovi metodi bulk funziona senza eccezioni`() = runBlocking {
        // Fake che NON implementa getAllProducts() né getSynonymsByProductId() e lancia su getByLevel3()
        val fakeRepo = object : CatalogRepository {
            private val taxonomy = listOf(
                TaxonomyLevel.Level1(1L, "Ortofrutta", 1),
                TaxonomyLevel.Level2(10L, "Ortaggi freschi", 1, 1L),
                TaxonomyLevel.Level3(100L, "Legumi freschi", 1, 10L),
                TaxonomyLevel.Level1(2L, "Altri acquisti", 2),
                TaxonomyLevel.Level2(20L, "Beni da classificare", 1, 2L),
                TaxonomyLevel.Level3(200L, "Alimentari da classificare", 1, 20L),
                TaxonomyLevel.Level3(201L, "Non alimentari da classificare", 2, 20L),
            )

            override fun search(query: String): Flow<List<CanonicalProduct>> = flowOf(emptyList())
            override suspend fun getById(id: Long): CanonicalProduct? = null
            override fun getTaxonomy(): Flow<List<TaxonomyLevel>> = flowOf(taxonomy)
        }

        val engine = CategorySuggestionEngine(fakeRepo)

        val result = engine.suggest("fagiolini")
        assertEquals(SuggestionConfidence.HIGH, result.topConfidence)
        assertEquals(100L, result.suggestions.first().level3Id)
        assertEquals("Legumi freschi", result.suggestions.first().level3Name)
        assertTrue(result.suggestions.first().exampleProducts.isEmpty())

        assertEquals(200L, engine.resolveUnclassifiedSuggestion(true)?.level3Id)
        assertEquals(201L, engine.resolveUnclassifiedSuggestion(false)?.level3Id)
        assertTrue(engine.examplesForLevel3(100L).isEmpty())
        assertTrue(engine.searchSimilarProducts("fagiolini").isEmpty())
    }

    @Test
    fun `tassonomia parziale senza L3 lessicale degrada su altro segnale senza eccezioni`() = runBlocking {
        val partialTaxonomy = listOf(
            TaxonomyLevel.Level1(1L, "Dispensa", 1),
            TaxonomyLevel.Level2(10L, "Legumi e semi", 1, 1L),
            TaxonomyLevel.Level3(134L, "Legumi secchi", 1, 10L),
        )
        val cannellini = CanonicalProduct(id = 1L, name = "Fagioli Cannellini", level3Id = 134L)
        val fakeRepo = object : CatalogRepository {
            override fun search(query: String): Flow<List<CanonicalProduct>> = flowOf(emptyList())
            override suspend fun getById(id: Long): CanonicalProduct? = cannellini.takeIf { it.id == id }
            override fun getTaxonomy(): Flow<List<TaxonomyLevel>> = flowOf(partialTaxonomy)
            override suspend fun getAllProducts(): List<CanonicalProduct> = listOf(cannellini)
        }

        val engine = CategorySuggestionEngine(fakeRepo)
        val result = engine.suggest("fagiolini")
        assertTrue("Deve degradare sul segnale catalogo disponibile", result.suggestions.isNotEmpty())
        assertEquals(134L, result.suggestions.first().level3Id)
    }

    @Test
    fun `regole apprese attive e prodotti user defined influenzano il punteggio`() = runBlocking {
        val taxonomy = listOf(
            TaxonomyLevel.Level1(1L, "Dispensa", 1),
            TaxonomyLevel.Level2(10L, "Speciale", 1, 1L),
            TaxonomyLevel.Level3(500L, "Ingredienti etnici", 1, 10L, isUserDefined = true),
            TaxonomyLevel.Level3(501L, "Altro", 2, 10L),
        )
        val productsState = MutableStateFlow(emptyList<CanonicalProduct>())
        val fakeCatalog = object : CatalogRepository {
            override fun search(query: String): Flow<List<CanonicalProduct>> = flowOf(
                productsState.value.filter { it.name.contains(query, ignoreCase = true) },
            )
            override suspend fun getById(id: Long): CanonicalProduct? =
                productsState.value.firstOrNull { it.id == id }
            override fun getTaxonomy(): Flow<List<TaxonomyLevel>> = flowOf(taxonomy)
            override suspend fun getAllProducts(): List<CanonicalProduct> = productsState.value
        }

        val rulesState = MutableStateFlow(
            listOf(
                LearnedRule(
                    id = "r1",
                    userExpression = "tempeh affumicato",
                    productId = 10L,
                    level3Id = 500L,
                    isActive = true,
                ),
                LearnedRule(
                    id = "r2",
                    userExpression = "prodotto disattivo",
                    productId = 11L,
                    level3Id = 501L,
                    isActive = false,
                ),
            ),
        )
        val fakeRules = object : LearnedRulesRepository {
            override fun getAll(): Flow<List<LearnedRule>> = rulesState
            override suspend fun insert(rule: LearnedRule) = Unit
            override suspend fun update(rule: LearnedRule) = Unit
            override suspend fun delete(ruleId: String) = Unit
            override suspend fun getByExpression(expression: String): LearnedRule? = null
            override suspend fun getById(ruleId: String): LearnedRule? = null
            override suspend fun getByExpressionAndProductId(expression: String, productId: Long): LearnedRule? = null
            override suspend fun upsertAtomic(rule: LearnedRule): LearnedRule = rule
        }

        val engine = CategorySuggestionEngine(fakeCatalog, fakeRules)

        // Regola attiva produce suggerimento con USER_HISTORY_OR_RULE
        val ruleHit = engine.suggest("tempeh affumicato")
        assertEquals(SuggestionConfidence.MEDIUM, ruleHit.topConfidence)
        assertEquals(500L, ruleHit.suggestions.first().level3Id)
        assertEquals(SuggestionReason.USER_HISTORY_OR_RULE, ruleHit.suggestions.first().reason)

        // Regola inattiva viene ignorata
        val inactiveHit = engine.suggest("prodotto disattivo")
        assertEquals(SuggestionConfidence.LOW, inactiveHit.topConfidence)
        assertTrue(inactiveHit.suggestions.isEmpty())

        // Prodotto user-defined aggiunto successivamente invalida la cache e viene trovato
        productsState.value = listOf(
            CanonicalProduct(id = 99L, name = "Gochujang coreano", level3Id = 500L, isUserDefined = true),
        )
        val userProductHit = engine.suggest("gochujang coreano")
        assertEquals(SuggestionConfidence.HIGH, userProductHit.topConfidence)
        assertEquals(500L, userProductHit.suggestions.first().level3Id)
        assertEquals(SuggestionReason.USER_HISTORY_OR_RULE, userProductHit.suggestions.first().reason)
        assertEquals(listOf("Gochujang coreano"), engine.examplesForLevel3(500L))
    }

    @Test
    fun `suggestFromProduct e resolveUnclassifiedSuggestion gestiscono null e tassonomia mancante`() = runBlocking {
        val emptyRepo = object : CatalogRepository {
            override fun search(query: String): Flow<List<CanonicalProduct>> = flowOf(emptyList())
            override suspend fun getById(id: Long): CanonicalProduct? = null
            override fun getTaxonomy(): Flow<List<TaxonomyLevel>> = flowOf(emptyList())
        }
        val engine = CategorySuggestionEngine(emptyRepo)

        assertNull(engine.suggestFromProduct(null))
        assertNull(engine.suggestFromProduct(CanonicalProduct(id = 1L, name = "Mela", level3Id = 999L)))
        assertNull(engine.resolveUnclassifiedSuggestion(true))
        assertNull(engine.resolveUnclassifiedSuggestion(false))
    }

    @Test
    fun `searchSimilarProducts gestisce idratazione ranking limiti spazi doppi e soglia caratteri`() = runBlocking {
        SqliteCatalogRepository.open().use { repo ->
            val engine = CategorySuggestionEngine(repo)

            assertTrue(engine.searchSimilarProducts("").isEmpty())
            assertTrue(engine.searchSimilarProducts("a").isEmpty())
            assertTrue(engine.searchSimilarProducts("   p ").isEmpty())
            assertTrue(engine.searchSimilarProducts("piselli", limit = 0).isEmpty())
            assertTrue(engine.searchSimilarProducts("piselli", limit = -3).isEmpty())

            val capped = engine.searchSimilarProducts("pasta", limit = 2)
            assertEquals(2, capped.size)

            val doubleSpaced = engine.searchSimilarProducts("piselli  freschi")
            val singleSpaced = engine.searchSimilarProducts("piselli freschi")
            assertTrue(doubleSpaced.isNotEmpty())
            assertEquals(singleSpaced.map { it.id }, doubleSpaced.map { it.id })

            val hydrated = doubleSpaced.first { it.name.equals("Piselli freschi", ignoreCase = true) }
            assertEquals("Legumi freschi", hydrated.level3Name)
            assertEquals("Ortaggi freschi", hydrated.level2Name)
            assertEquals("Ortofrutta", hydrated.level1Name)
            assertNotNull(hydrated.level2Id)
            assertNotNull(hydrated.level1Id)
        }

        // Verifica ordine di ranking: exact > prefix > token > substring
        val rankTaxonomy = listOf(
            TaxonomyLevel.Level1(1L, "Dispensa", 1),
            TaxonomyLevel.Level2(10L, "Conserve", 1, 1L),
            TaxonomyLevel.Level3(100L, "Salse", 1, 10L),
        )
        val rankProducts = listOf(
            CanonicalProduct(id = 1L, name = "Superpesto verde", level3Id = 100L), // substring
            CanonicalProduct(id = 2L, name = "Sugo al pesto", level3Id = 100L), // token
            CanonicalProduct(id = 3L, name = "Pesto genovese", level3Id = 100L), // prefix
            CanonicalProduct(id = 4L, name = "Pesto", level3Id = 100L), // exact
        )
        val rankRepo = object : CatalogRepository {
            override fun search(query: String): Flow<List<CanonicalProduct>> = flowOf(
                rankProducts.filter { it.name.contains(query, ignoreCase = true) },
            )
            override suspend fun getById(id: Long): CanonicalProduct? = rankProducts.firstOrNull { it.id == id }
            override fun getTaxonomy(): Flow<List<TaxonomyLevel>> = flowOf(rankTaxonomy)
            override suspend fun getAllProducts(): List<CanonicalProduct> = rankProducts
        }
        val rankEngine = CategorySuggestionEngine(rankRepo)
        val ranked = rankEngine.searchSimilarProducts("pesto")
        assertEquals(listOf("Pesto", "Pesto genovese", "Sugo al pesto", "Superpesto verde"), ranked.map { it.name })
    }

    @Test
    fun `sinonimi puri dangling synonyms max 3 candidati e overlap regola appresa`() = runBlocking {
        val taxonomy = listOf(
            TaxonomyLevel.Level1(1L, "Alimenti", 1),
            TaxonomyLevel.Level2(10L, "Gastronomia", 1, 1L),
            TaxonomyLevel.Level3(100L, "Specialità rustiche", 1, 10L),
            TaxonomyLevel.Level3(101L, "Fesa", 2, 10L),
            TaxonomyLevel.Level3(102L, "Arrosto", 3, 10L),
            TaxonomyLevel.Level3(103L, "Bollito", 4, 10L),
            TaxonomyLevel.Level3(104L, "Pollo", 5, 10L),
        )
        val products = listOf(
            CanonicalProduct(id = 1L, name = "Preparato artigianale", level3Id = 100L),
            CanonicalProduct(id = 2L, name = "Petto sottile", level3Id = 101L),
            CanonicalProduct(id = 3L, name = "Filetto speciale", level3Id = 102L),
            CanonicalProduct(id = 4L, name = "Preparato misto", level3Id = 103L),
            CanonicalProduct(id = 5L, name = "Tagliato avicolo", level3Id = 104L),
        )
        val synonyms = mapOf(
            1L to listOf("tacchino a", "galantina speciale"),
            2L to listOf("sottile speciale"),
            3L to listOf("sottile speciale"),
            4L to listOf("sottile speciale"),
            5L to listOf("sottile speciale"),
        )
        val rulesRepo = object : LearnedRulesRepository {
            private val rules = listOf(
                LearnedRule(
                    id = "r1",
                    userExpression = "tempeh",
                    productId = 4L,
                    level3Id = 103L,
                    isActive = true,
                ),
            )

            override fun getAll(): Flow<List<LearnedRule>> = flowOf(rules)
            override suspend fun insert(rule: LearnedRule) = Unit
            override suspend fun update(rule: LearnedRule) = Unit
            override suspend fun delete(ruleId: String) = Unit
            override suspend fun getByExpression(expression: String): LearnedRule? = null
            override suspend fun getById(ruleId: String): LearnedRule? = null
            override suspend fun getByExpressionAndProductId(expression: String, productId: Long): LearnedRule? = null
            override suspend fun upsertAtomic(rule: LearnedRule): LearnedRule = rule
        }
        val fakeCatalog = object : CatalogRepository {
            override fun search(query: String): Flow<List<CanonicalProduct>> = flowOf(emptyList())
            override suspend fun getById(id: Long): CanonicalProduct? = products.firstOrNull { it.id == id }
            override fun getTaxonomy(): Flow<List<TaxonomyLevel>> = flowOf(taxonomy)
            override suspend fun getAllProducts(): List<CanonicalProduct> = products
            override suspend fun getSynonymsByProductId(): Map<Long, List<String>> = synonyms
        }

        val engine = CategorySuggestionEngine(fakeCatalog, rulesRepo)

        // Sinonimo tronco "tacchino a" viene ignorato; match puro da sinonimo "galantina speciale" -> CATALOG_PRODUCT_MATCH
        assertTrue(engine.suggest("tacchino").suggestions.isEmpty())
        val synHit = engine.suggest("galantina speciale")
        assertTrue(synHit.suggestions.isNotEmpty())
        assertEquals(100L, synHit.suggestions.first().level3Id)
        assertEquals(SuggestionReason.CATALOG_PRODUCT_MATCH, synHit.suggestions.first().reason)

        // Query con > 3 L3 candidate viene troncata a MAX_SUGGESTIONS (3)
        val capped = engine.suggest("sottile speciale")
        assertEquals(3, capped.suggestions.size)

        // Regola appresa tramite token overlap parziale (query multi-termine contiene token della regola)
        val overlapRule = engine.suggest("tempeh bio artigianale")
        assertTrue(overlapRule.suggestions.isNotEmpty())
        assertEquals(103L, overlapRule.suggestions.first().level3Id)
        assertEquals(SuggestionReason.USER_HISTORY_OR_RULE, overlapRule.suggestions.first().reason)
    }

    @Test
    fun `test matrix review su catalog db reale - hint sinomini tassonomia modificatori e falsi amici`() = runBlocking {
        SqliteCatalogRepository.open().use { repo ->
            val engine = CategorySuggestionEngine(repo)

            // Birra: "birra senza" (dangling) filtrato -> Birre analcoliche non deve superare Lager e pils
            val birraNames = engine.suggest("birra").suggestions.map { it.level3Name }
            assertEquals("Birre non specificate", birraNames.first())
            val analcolicheIdx = birraNames.indexOf("Birre analcoliche")
            val lagerIdx = birraNames.indexOf("Lager e pils")
            assertTrue(
                "Birre analcoliche non deve precedere Lager e pils: $birraNames",
                analcolicheIdx == -1 || (lagerIdx in 0 until analcolicheIdx),
            )

            // Hint L3 diretto su prodotto ambiguo o ignoto
            val directL3 = engine.suggest("prodotto misterioso", hint = "legumi secchi")
            assertEquals("Legumi secchi", directL3.suggestions.first().level3Name)
            assertEquals(SuggestionReason.TAXONOMY_NAME_MATCH, directL3.suggestions.first().reason)

            // Hint L1 ("carne") sovrascrive hit lessicale su altro ramo e non viene oscurato da L2 surgelati
            val meatHint = engine.suggest("tofu", hint = "carne")
            assertEquals("Carne e salumi", meatHint.suggestions.first().level1Name)

            // Hint L2 con qualificatori extra ("reparto formaggi freschi")
            val cheeseHint = engine.suggest("prodotto nuovo", hint = "reparto formaggi freschi")
            assertEquals("Formaggi", cheeseHint.suggestions.first().level2Name)
            assertTrue(cheeseHint.suggestions.first().level3Name in setOf("Ricotta e altri formaggi freschi", "Mozzarella, burrata e fiordilatte"))

            // Hint "simile a ..." su prodotto ignoto + proiezione modificatori nei simile
            val similePiselli = engine.suggest("prodotto ignoto", hint = "simile ai piselli")
            assertEquals("Legumi freschi", similePiselli.suggestions.first().level3Name)

            val simileAsparagiSurgelati = engine.suggest("prodotto ignoto", hint = "simile agli asparagi surgelati")
            assertEquals("Surgelati", simileAsparagiSurgelati.suggestions.first().level1Name)
            assertEquals("Verdure e legumi", simileAsparagiSurgelati.suggestions.first().level3Name)

            val simileMirtilliSurgelati = engine.suggest("prodotto ignoto", hint = "simile ai mirtilli surgelati")
            assertEquals("Surgelati", simileMirtilliSurgelati.suggestions.first().level1Name)
            assertEquals("Frutta e frutti di bosco", simileMirtilliSurgelati.suggestions.first().level3Name)

            // TAXONOMY_NAME_MATCH puro ("mobili e scaffali")
            val mobili = engine.suggest("mobili e scaffali")
            assertEquals(SuggestionReason.TAXONOMY_NAME_MATCH, mobili.suggestions.first().reason)
            assertEquals("Mobili e scaffali", mobili.suggestions.first().level3Name)

            // FRESH ("pasta fresca", "fagioli freschi")
            assertEquals("Pasta fresca non ripiena", engine.suggest("pasta fresca").suggestions.first().level3Name)
            assertEquals("Legumi freschi", engine.suggest("fagioli freschi").suggestions.first().level3Name)

            // NON_FOOD_HOME e BABY
            assertEquals("Ferramenta, manutenzione e giardino", engine.suggest("lampadina led").suggestions.first().level1Name)
            assertEquals("Infanzia", engine.suggest("pannolini").suggestions.first().level1Name)

            // Proiezioni non-legume FROZEN / CANNED_OR_JARRED / DRIED
            val spinaciSurgelati = engine.suggest("spinaci surgelati")
            assertEquals("Surgelati", spinaciSurgelati.suggestions.first().level1Name)
            assertEquals("Verdure e legumi", spinaciSurgelati.suggestions.first().level3Name)

            val pescheSciroppate = engine.suggest("pesche sciroppate")
            assertEquals("Frutta sciroppata e puree", pescheSciroppate.suggestions.first().level3Name)

            val pomodoriSecchi = engine.suggest("pomodori secchi")
            assertTrue(pomodoriSecchi.suggestions.first().level3Name != "Pomodori freschi")

            // Omografi protetti e contesti specifici
            assertEquals("Pasta secca", engine.suggest("penne").suggestions.first().level3Name)
            assertEquals("Penne e matite", engine.suggest("penne blu").suggestions.first().level3Name)

            assertEquals("Coniglio", engine.suggest("conigli").suggestions.first().level3Name)
            assertEquals("Animali", engine.suggest("fieno per conigli").suggestions.first().level1Name)

            assertEquals("Bevande", engine.suggest("caffe per moka").suggestions.first().level1Name)

            // Flessioni singolare->plurale e plurale corretto (no pesci -> pesca)
            assertEquals("Olive e capperi", engine.suggest("oliva").suggestions.first().level3Name)
            assertEquals("Biscotti e wafer", engine.suggest("biscotto").suggestions.first().level3Name)
            val pesci = engine.suggest("pesci")
            assertTrue(pesci.suggestions.first().level1Name != "Ortofrutta")

            // Cornetti da forno vs fagiolini/cornetti ortofrutta
            assertEquals("Cornetti e brioche", engine.suggest("cornetti alla nutella").suggestions.first().level3Name)
            assertEquals("Cornetti e brioche", engine.suggest("cornetti integrali bio").suggestions.first().level3Name)

            // Head-first e no carrier su olio/aceto/sugo
            assertEquals("Sughi, pesti e salse da cucina", engine.suggest("pesto di rucola").suggestions.first().level3Name)
            assertEquals("Oli, condimenti e salse", engine.suggest("olio di noci").suggestions.first().level2Name)

            // Ordine token in multi-word ("latte al cioccolato" vs "cioccolato al latte")
            assertEquals("Latte, yogurt e dessert", engine.suggest("latte al cioccolato").suggestions.first().level2Name)
            assertEquals("Cioccolato e praline", engine.suggest("cioccolato al latte").suggestions.first().level3Name)

            // Lettere vitamina preservate
            assertEquals("Integratori, vitamine e sali", engine.suggest("vitamina c masticabile").suggestions.first().level3Name)

            // Esclusioni falsi modificatori DRIED / CANNED_OR_JARRED / PERSONAL CARE
            assertEquals("Frutta a guscio", engine.suggest("frutta secca").suggestions.first().level3Name)
            assertEquals("Latte fresco", engine.suggest("latte fresco in vetro").suggestions.first().level3Name)
            val teLattina = engine.suggest("te alla pesca in lattina").suggestions.first()
            assertEquals("Bevande", teLattina.level1Name)
            assertTrue(teLattina.level3Name in setOf("Tè e tisane", "Tè e caffè freddi pronti"))
            assertEquals("Igiene e cura della persona", engine.suggest("detergente intimo").suggestions.first().level1Name)
            assertEquals("Igiene e cura della persona", engine.suggest("olio per capelli").suggestions.first().level1Name)

            // Token modificatori puri non devono inflazionare match catalogo/tassonomia
            val unknownFrozen = engine.suggest("xzqwert surgelato")
            assertEquals(SuggestionConfidence.LOW, unknownFrozen.topConfidence)
            assertTrue(unknownFrozen.suggestions.isEmpty())

            val gyozaFrozen = engine.suggest("gyoza surgelati")
            assertEquals(SuggestionConfidence.LOW, gyozaFrozen.topConfidence)

            // Apostrofo curvo, preposizione iniziale, testa vuota post-filtro e diminutivi >= 5 char stem
            assertEquals("Verdure conservate, sott'oli e sottaceti", engine.suggest("sott’oli").suggestions.first().level3Name)

            val parsedJar = SemanticCategoryLexicon.parseQuery("in barattolo di vetro")
            assertTrue(parsedJar.hasPrepositionSplit)
            assertEquals(listOf("barattolo"), parsedJar.headTokens)
            assertEquals(listOf("vetro"), parsedJar.tailTokens)
            assertEquals("Legumi in scatola e in vaso", engine.suggest("ceci in barattolo di vetro").suggestions.first().level3Name)

            val parsedBioSoia = SemanticCategoryLexicon.parseQuery("bio di soia")
            assertFalse(parsedBioSoia.hasPrepositionSplit)
            assertEquals(listOf("soia"), parsedBioSoia.headTokens)
            val bioSoia = engine.suggest("bio di soia")
            assertFalse(bioSoia.suggestions.isEmpty())

            // Diminutivi con stem >= 5 non devono catturare parole con stem di 4 lettere
            assertNull(SemanticCategoryLexicon.diminutiveStem("cappotto"))
            assertNull(SemanticCategoryLexicon.diminutiveStem("cartone"))
            assertEquals(SuggestionConfidence.LOW, engine.suggest("cappotto").topConfidence)
            assertEquals(SuggestionConfidence.LOW, engine.suggest("cartone").topConfidence)
        }
    }

    @Test
    fun `SqliteCatalogRepository getAllProducts restituisce null per level2Id e level1Id su LEFT JOIN mancanti`() = runBlocking {
        val tempDb = java.nio.file.Files.createTempFile("togo-null-join-", ".db").toFile()
        try {
            Class.forName("org.sqlite.JDBC")
            java.sql.DriverManager.getConnection("jdbc:sqlite:${tempDb.invariantSeparatorsPath}").use { conn ->
                conn.createStatement().use { stmt ->
                    stmt.execute("CREATE TABLE TAXONOMY_LEVEL_1 (id INTEGER PRIMARY KEY, name TEXT, sortOrder INTEGER)")
                    stmt.execute("CREATE TABLE TAXONOMY_LEVEL_2 (id INTEGER PRIMARY KEY, level1_id INTEGER, name TEXT, sortOrder INTEGER)")
                    stmt.execute("CREATE TABLE TAXONOMY_LEVEL_3 (id INTEGER PRIMARY KEY, level2_id INTEGER, name TEXT, sortOrder INTEGER, is_user_defined INTEGER DEFAULT 0)")
                    stmt.execute("CREATE TABLE CANONICAL_PRODUCT (id INTEGER PRIMARY KEY, name TEXT, level3_id INTEGER, is_user_defined INTEGER DEFAULT 0)")
                    stmt.execute("CREATE TABLE SYNONYM (id INTEGER PRIMARY KEY, product_id INTEGER, term TEXT)")
                    stmt.execute("INSERT INTO CANONICAL_PRODUCT (id, name, level3_id, is_user_defined) VALUES (1, 'Orfano', 9999, 0)")
                }
            }
            SqliteCatalogRepository.open(tempDb).use { repo ->
                val all = repo.getAllProducts()
                assertEquals(1, all.size)
                assertNull(all.first().level2Id)
                assertNull(all.first().level1Id)
                assertNull(all.first().level3Name)
            }
        } finally {
            tempDb.delete()
        }
    }
}
