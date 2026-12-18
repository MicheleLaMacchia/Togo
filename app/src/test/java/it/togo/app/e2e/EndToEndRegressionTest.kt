package it.togo.app.e2e

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Looper
import android.speech.RecognizerIntent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.swipeLeft
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import it.togo.app.MainActivity
import it.togo.app.data.database.TogoDatabase
import it.togo.app.data.voice.AndroidVoiceRecognitionGateway
import it.togo.app.di.databaseModule
import it.togo.app.di.domainModule
import it.togo.app.di.presentationModule
import it.togo.app.di.repositoryModule
import it.togo.app.domain.model.ActionItem
import it.togo.app.domain.model.ActionScope
import it.togo.app.domain.model.ActionUrgency
import it.togo.app.domain.model.HistoricalItem
import it.togo.app.domain.model.ProductAttribute
import it.togo.app.domain.model.ShoppingItem
import it.togo.app.domain.model.StandardUnit
import it.togo.app.domain.model.TaxonomyLevel
import it.togo.app.domain.parser.ParsedCommand
import it.togo.app.domain.product.ProductUnitResolver
import it.togo.app.domain.repository.CatalogRepository
import it.togo.app.domain.repository.HistoryRepository
import it.togo.app.domain.repository.LearnedRulesRepository
import it.togo.app.domain.repository.ShoppingListRepository
import it.togo.app.domain.repository.UserAttributeRepository
import it.togo.app.domain.usecase.AssignCanonicalCategoryUseCase
import it.togo.app.domain.usecase.CorrectCategoryUseCase
import it.togo.app.domain.usecase.CreateCanonicalProductUseCase
import it.togo.app.domain.usecase.CreateUserLevel3UseCase
import it.togo.app.domain.usecase.ShareListUseCase
import it.togo.app.domain.usecase.ResolveVoiceProductUseCase
import it.togo.app.domain.voice.ConversationalVoiceGateway
import it.togo.app.domain.voice.ErrorCode
import it.togo.app.domain.voice.TextToSpeechGateway
import it.togo.app.domain.voice.TextToSpeechState
import it.togo.app.domain.voice.VoiceRecognitionResult
import it.togo.app.domain.voice.VoiceRecognitionState
import it.togo.app.presentation.activelist.ActiveListViewModel
import it.togo.app.presentation.additem.AddItemUiEvent
import it.togo.app.presentation.additem.AddItemViewModel
import it.togo.app.presentation.history.HistoryViewModel
import it.togo.app.presentation.voice.VoiceAssistantViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.FixMethodOrder
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import org.koin.android.ext.koin.androidContext
import org.koin.androidx.viewmodel.dsl.viewModel
import org.koin.core.context.GlobalContext
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * Suite di regressione end-to-end su Robolectric contro l'app reale:
 * - TogoApplication / Koin DI reali (tutti i 4 moduli)
 * - TogoDatabase.build(context) copiato da assets/catalog.db (v1 -> migrazioni 1..7)
 * - MainActivity + AppNavigator + tutte le schermate Compose reali
 *
 * I test 01..06 verificano i flussi utente end-to-end completi.
 * Il test 07 verifica che tutti i bug corretti non regrediscano.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class EndToEndRegressionTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private lateinit var context: Context

    companion object {
        @JvmStatic
        @org.junit.AfterClass
        fun tearDownClass() {
            runCatching {
                val instanceField = TogoDatabase::class.java.getDeclaredField("INSTANCE")
                instanceField.isAccessible = true
                val existing = instanceField.get(null) as? TogoDatabase
                existing?.close()
                instanceField.set(null, null)
            }
            stopKoin()
        }
    }

    @Before
    fun setupCleanAppEnvironment() {
        context = ApplicationProvider.getApplicationContext()
        if (GlobalContext.getOrNull() == null) {
            resetDatabaseSingletonAndFiles()
            startKoin {
                androidContext(context)
                modules(domainModule, databaseModule, repositoryModule, presentationModule)
            }
        }
        clearMutableDatabaseTables()
        GlobalContext.get().get<AndroidVoiceRecognitionGateway>().apply {
            reset()
            unregisterLauncher()
        }
    }

    @After
    fun tearDown() {
        clearMutableDatabaseTables()
        GlobalContext.getOrNull()?.get<AndroidVoiceRecognitionGateway>()?.apply {
            reset()
            unregisterLauncher()
        }
    }

    private fun clearMutableDatabaseTables() {
        val db = GlobalContext.get().get<TogoDatabase>()
        val sqlDb = db.openHelper.writableDatabase
        sqlDb.execSQL("DELETE FROM SHOPPING_ITEM")
        sqlDb.execSQL("DELETE FROM HISTORICAL_ITEM")
        sqlDb.execSQL("DELETE FROM ACTION_ITEM")
        sqlDb.execSQL("DELETE FROM LEARNED_RULE")
        sqlDb.execSQL("DELETE FROM USER_ATTRIBUTE")
        sqlDb.execSQL("DELETE FROM SYNONYM WHERE product_id IN (SELECT id FROM CANONICAL_PRODUCT WHERE is_user_defined = 1)")
        sqlDb.execSQL("DELETE FROM CANONICAL_PRODUCT WHERE is_user_defined = 1")
        sqlDb.execSQL("DELETE FROM TAXONOMY_LEVEL_3 WHERE is_user_defined = 1")
    }

    private fun resetDatabaseSingletonAndFiles() {
        val instanceField = TogoDatabase::class.java.getDeclaredField("INSTANCE")
        instanceField.isAccessible = true
        val existing = instanceField.get(null) as? TogoDatabase
        existing?.close()
        instanceField.set(null, null)
        context.deleteDatabase("togo.db")
    }

    private fun pumpMainLooperAndClock(stepMs: Long = 100L) {
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(stepMs, java.util.concurrent.TimeUnit.MILLISECONDS)
        composeRule.mainClock.advanceTimeBy(stepMs)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    private fun ComposeTestRule.waitForCondition(timeoutMillis: Long = 8_000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMillis
        while (System.currentTimeMillis() < deadline) {
            pumpMainLooperAndClock()
            if (condition()) return
            Thread.sleep(25)
        }
        pumpMainLooperAndClock()
        if (!condition()) {
            val roots = onAllNodes(isRoot())
            val count = roots.fetchSemanticsNodes().size
            println("TIMEOUT TREE DUMP (roots=$count):")
            for (i in 0 until count) {
                println("--- ROOT $i ---\n" + roots[i].printToString(maxDepth = Int.MAX_VALUE))
            }
        }
        waitUntil(500, condition)
    }

    private fun ComposeTestRule.waitForText(
        text: String,
        substring: Boolean = false,
        ignoreCase: Boolean = false,
        timeoutMillis: Long = 8_000,
    ) {
        waitForCondition(timeoutMillis) {
            onAllNodesWithText(text, substring = substring, ignoreCase = ignoreCase).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun ComposeTestRule.waitUntilMissingText(text: String, substring: Boolean = false, timeoutMillis: Long = 8_000) {
        waitForCondition(timeoutMillis) {
            onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isEmpty()
        }
    }

    private fun ComposeTestRule.waitForContentDescription(desc: String, substring: Boolean = false, timeoutMillis: Long = 8_000) {
        waitForCondition(timeoutMillis) {
            onAllNodesWithContentDescription(desc, substring = substring).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun addManualProductViaUi(
        searchQuery: String,
        productExactName: String,
        quantity: String? = null,
        unitDisplayName: String? = null,
        brand: String? = null,
        variant: String? = null,
    ) {
        composeRule.onNodeWithContentDescription("Aggiungi voce").performClick()
        composeRule.waitForText("Cerca prodotto")

        composeRule.onNode(hasSetTextAction()).performTextInput(searchQuery)
        composeRule.waitForText(productExactName, timeoutMillis = 8_000)
        composeRule.onAllNodesWithText(productExactName).onFirst().performClick()

        // Step 2: Quantità e unità
        composeRule.waitForText("Quantità e unità")
        if (quantity != null) {
            composeRule.onNode(hasSetTextAction()).performTextClearance()
            composeRule.onNode(hasSetTextAction()).performTextInput(quantity)
        }
        if (unitDisplayName != null) {
            composeRule.onNodeWithText(unitDisplayName).performClick()
        }
        composeRule.onNodeWithText("Avanti").performClick()

        // Step 3: Attributi
        composeRule.waitForText("Attributi (opzionali)")
        if (brand != null) {
            composeRule.onAllNodes(hasSetTextAction())[0].performTextInput(brand)
        }
        if (variant != null) {
            composeRule.onAllNodes(hasSetTextAction())[1].performTextInput(variant)
        }
        composeRule.onNodeWithText("Avanti").performClick()

        // Step 4: Conferma
        composeRule.waitForText("Riepilogo")
        composeRule.onNodeWithText("Aggiungi").performClick()
        composeRule.waitUntilMissingText("Riepilogo")
    }

    @Test
    fun test01_coldStart_catalogAssetMigrationAndEmptyState() {
        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.waitForText("Spesa (0)")
            composeRule.onNodeWithText("La tua lista è vuota").assertIsDisplayed()
            composeRule.onNodeWithTag("add_manual_button").assertIsDisplayed()
            composeRule.onNodeWithContentDescription("Aggiungi a voce").assertIsDisplayed()

            // Verifica che catalog.db (user_version=1 -> migrato a v8) non sia stato svuotato
            val catalogRepo = GlobalContext.get().get<CatalogRepository>()
            val taxonomy = runBlocking { catalogRepo.getTaxonomy().first() }
            val l1Count = taxonomy.filterIsInstance<TaxonomyLevel.Level1>().size
            val l2Count = taxonomy.filterIsInstance<TaxonomyLevel.Level2>().size
            val l3Count = taxonomy.filterIsInstance<TaxonomyLevel.Level3>().size
            assertEquals("22 categorie L1 dopo migrazione 1->7", 22, l1Count)
            assertEquals("100 categorie L2 dopo migrazione 1->7", 100, l2Count)
            assertEquals("455 categorie L3 dopo migrazione 1->7", 455, l3Count)

            val dbVersion = GlobalContext.get().get<TogoDatabase>().openHelper.readableDatabase.version
            assertEquals("Database migrato a user_version = 8", 8, dbVersion)

            val caffeResults = runBlocking { catalogRepo.search("caffe").first() }
            assertTrue("Ricerca accent-fold 'caffe' deve trovare prodotti", caffeResults.isNotEmpty())
        }
    }

    @Test
    fun test02_shoppingFullLifecycle_addSearch_alphabeticalCategories_edit_deleteUndo_checkOff_uncheck_checkout_undo_history() {
        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.waitForText("Spesa (0)")

            // 1. Aggiunta manuale con accent-fold ("caffe" -> "Caffè") e marca/variante;
            //    per Bug 1 risolto, Caffè usa unità di peso (g/kg/conf) anziché volume
            addManualProductViaUi(
                searchQuery = "caffe",
                productExactName = "Caffè",
                quantity = "2",
                unitDisplayName = "g",
                brand = "Lavazza",
                variant = "Espresso",
            )
            composeRule.waitForText("Spesa (1)")
            composeRule.onNodeWithText("Caffè").assertIsDisplayed()
            composeRule.onNodeWithText("Lavazza · Espresso").assertIsDisplayed()

            // 2. Aggiungi prodotto Ortofrutta ("Mela Golden") e Dispensa ("Spaghetti") per verificare ordine alfabetico L1
            //    BEVANDE (Caffè) < DISPENSA (Spaghetti) < ORTOFRUTTA (Mela Golden)
            addManualProductViaUi(
                searchQuery = "mela",
                productExactName = "Mela Golden",
                quantity = "1",
            )
            addManualProductViaUi(
                searchQuery = "spaghetti",
                productExactName = "Spaghetti",
                quantity = "2",
            )
            composeRule.waitForText("Spesa (3)")

            // Verifica ordine di visita L1 definito dalla tassonomia.
            val bevandeTop = composeRule.onNodeWithText("BEVANDE").fetchSemanticsNode().boundsInRoot.top
            val dispensaTop = composeRule.onNodeWithText("DISPENSA").fetchSemanticsNode().boundsInRoot.top
            val ortofruttaTop = composeRule.onNodeWithText("ORTOFRUTTA").fetchSemanticsNode().boundsInRoot.top
            assertTrue("ORTOFRUTTA deve precedere DISPENSA ($ortofruttaTop < $dispensaTop)", ortofruttaTop < dispensaTop)
            assertTrue("DISPENSA deve precedere BEVANDE ($dispensaTop < $bevandeTop)", dispensaTop < bevandeTop)

            // 3. Modifica voce esistente ("Mela Golden") -> parte dallo step 2 ("Quantità e unità"), cambia quantità in 3
            composeRule.onNodeWithText("Mela Golden").performClick()
            composeRule.waitForText("Quantità e unità")
            composeRule.onNode(hasSetTextAction()).performTextClearance()
            composeRule.onNode(hasSetTextAction()).performTextInput("3")
            composeRule.onNodeWithText("Avanti").performClick()
            composeRule.waitForText("Attributi (opzionali)")
            composeRule.onNodeWithText("Avanti").performClick()
            composeRule.waitForText("Riepilogo")
            composeRule.onNodeWithText("Salva").performClick()
            composeRule.waitUntilMissingText("Riepilogo")
            composeRule.waitForText("3 kg", substring = true)

            // 3b. Elimina voce con swipe a sinistra + cestino -> snackbar undo -> Annulla -> ripristinata
            composeRule.onNodeWithText("Spaghetti").performTouchInput { swipeLeft() }
            repeat(3) { pumpMainLooperAndClock() }
            composeRule.onNodeWithContentDescription("Elimina Spaghetti").performClick()
            composeRule.waitForText("Voce eliminata")
            composeRule.waitForText("Spesa (2)")
            composeRule.onNodeWithText("Annulla").performClick()
            composeRule.waitForText("Spesa (3)")
            composeRule.onNodeWithText("Spaghetti").assertIsDisplayed()

            // 4. Spunta "Caffè" -> attende 300ms -> passa in "Presi (1)"
            composeRule.onNodeWithContentDescription("Spunta Caffè.").performClick()
            composeRule.waitForText("Presi (1)", timeoutMillis = 5_000)
            composeRule.waitForText("Spesa (2)")

            // 5. Deseleziona da "Presi" -> torna immediatamente in lista attiva
            composeRule.onNodeWithContentDescription("Deseleziona Caffè.").performClick()
            composeRule.waitForText("Spesa (3)", timeoutMillis = 5_000)
            composeRule.waitUntilMissingText("Presi (1)")
            composeRule.waitForContentDescription("Spunta Caffè.", timeoutMillis = 5_000)

            // 6. Ri-spunta "Caffè" -> Concludi spesa -> Snackbar singolare + rimessa in lista
            composeRule.onNodeWithContentDescription("Spunta Caffè.").performClick()
            composeRule.waitForText("Presi (1)", timeoutMillis = 5_000)
            composeRule.onNodeWithTag("checkout_button").performScrollTo().performClick()
            composeRule.waitForText("Spesa conclusa (1 voce)")
            composeRule.onNodeWithText("Rimetti in lista").performClick()

            // Dopo undo checkout: tornano 3 voci attive e Caffè non è più spuntato
            composeRule.waitForText("Spesa (3)", timeoutMillis = 5_000)
            composeRule.waitForContentDescription("Spunta Caffè.", timeoutMillis = 5_000)

            // 7. Checkout definitivo -> Storico -> verifica quantità formattata, ricerca accent-fold e riaggiunta
            composeRule.onNodeWithContentDescription("Spunta Caffè.").performClick()
            composeRule.waitForText("Presi (1)", timeoutMillis = 5_000)
            composeRule.onNodeWithTag("checkout_button").performScrollTo().performClick()
            composeRule.waitForText("Spesa (2)")

            composeRule.onNodeWithContentDescription("Storico").performClick()
            composeRule.waitForText("Storico")
            composeRule.waitForText("Caffè")
            composeRule.onNodeWithText("2 grammi").assertIsDisplayed()

            // Ricerca accent-fold nello Storico ("caffe" trova "Caffè")
            composeRule.onNode(hasSetTextAction()).performTextInput("caffe")
            repeat(3) { pumpMainLooperAndClock() }
            composeRule.onNodeWithText("Caffè").assertIsDisplayed()
            composeRule.onNode(hasSetTextAction()).performTextClearance()
            repeat(3) { pumpMainLooperAndClock() }

            // Riaggiunge da storico
            composeRule.onNodeWithText("+").performClick()
            composeRule.waitForText("Aggiunto alla lista")
            // Secondo tap -> già presente
            composeRule.onNodeWithText("+").performClick()
            composeRule.waitForText("Già nella lista")

            composeRule.onNodeWithContentDescription("Indietro").performClick()
            composeRule.waitForText("Spesa (3)")
        }
    }

    @Test
    fun test03_actionsDaFareFullLifecycle_add_duplicate_edit_checkOff_fatte_uncheck_deleteUndo_conclude_back() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            composeRule.waitForText("Spesa (0)")

            // Vai alla pagina "Da fare"
            composeRule.onNodeWithContentDescription("Vai a Da fare").performClick()
            composeRule.waitForText("Da fare (0)")
            composeRule.onNodeWithText("Nessuna azione da fare").assertIsDisplayed()

            // Aggiungi prima azione: "Chiamare idraulico", Urgente, Casa
            composeRule.onNodeWithContentDescription("Aggiungi azione").performClick()
            composeRule.waitForText("Aggiungi cosa da fare")
            repeat(5) { pumpMainLooperAndClock() }
            composeRule.onNode(hasSetTextAction()).performTextInput("Chiamare idraulico")
            composeRule.onNodeWithText("Urgente").performSemanticsAction(SemanticsActions.OnClick)
            composeRule.onNodeWithText("Casa").performSemanticsAction(SemanticsActions.OnClick)
            composeRule.onNodeWithText("Aggiungi").performSemanticsAction(SemanticsActions.OnClick)
            composeRule.waitUntilMissingText("Aggiungi cosa da fare")
            composeRule.waitForText("Da fare (1)")
            composeRule.onNodeWithText("Chiamare idraulico").assertIsDisplayed()

            // Verifica duplicato inline (case-insensitive + spazi multipli)
            composeRule.onNodeWithContentDescription("Aggiungi azione").performClick()
            composeRule.waitForText("Aggiungi cosa da fare")
            repeat(5) { pumpMainLooperAndClock() }
            composeRule.onNode(hasSetTextAction()).performTextInput("  chiamare   idraulico ")
            composeRule.onNodeWithText("Urgente").performSemanticsAction(SemanticsActions.OnClick)
            composeRule.onNodeWithText("Casa").performSemanticsAction(SemanticsActions.OnClick)
            composeRule.onNodeWithText("Aggiungi").performSemanticsAction(SemanticsActions.OnClick)
            composeRule.waitForText("Azione già presente")
            composeRule.onNodeWithText("Annulla").performSemanticsAction(SemanticsActions.OnClick)
            composeRule.waitUntilMissingText("Aggiungi cosa da fare")

            // Aggiungi seconda azione e modifica la prima
            composeRule.onNodeWithText("Chiamare idraulico").performClick()
            composeRule.waitForText("Modifica cosa da fare")
            repeat(5) { pumpMainLooperAndClock() }
            composeRule.onNode(hasSetTextAction()).performTextClearance()
            composeRule.onNode(hasSetTextAction()).performTextInput("Chiamare elettricista")
            composeRule.onNodeWithText("Salva").performSemanticsAction(SemanticsActions.OnClick)
            composeRule.waitUntilMissingText("Modifica cosa da fare")
            composeRule.waitForText("Chiamare elettricista")

            // Spunta azione -> sposta in Fatte (1)
            composeRule.onNodeWithContentDescription("Spunta Chiamare elettricista.").performClick()
            composeRule.waitForText("Fatte (1)", timeoutMillis = 5_000)
            composeRule.waitForText("Da fare (0)")

            // Deseleziona da Fatte -> torna in attiva
            composeRule.onNodeWithContentDescription("Deseleziona Chiamare elettricista.").performClick()
            composeRule.waitForText("Da fare (1)", timeoutMillis = 5_000)
            composeRule.waitUntilMissingText("Fatte (1)")

            // Elimina con swipe a sinistra + cestino -> snackbar undo -> Annulla -> ripristinata
            composeRule.onNodeWithTag("action_row_swipe_content").performTouchInput { swipeLeft() }
            repeat(3) { pumpMainLooperAndClock() }
            composeRule.onNodeWithContentDescription("Elimina Chiamare elettricista").performClick()
            composeRule.waitForText("Azione eliminata")
            composeRule.waitForText("Da fare (0)")
            composeRule.onNodeWithText("Annulla").performClick()
            composeRule.waitForText("Da fare (1)")

            // Spunta e Concludi attività -> dialog conferma -> eliminazione definitiva
            composeRule.onNodeWithContentDescription("Spunta Chiamare elettricista.").performClick()
            composeRule.waitForText("Fatte (1)", timeoutMillis = 5_000)
            composeRule.onNodeWithTag("conclude_actions_button").performScrollTo().performClick()
            composeRule.waitForText("Concludere le attività?")
            composeRule.onNodeWithTag("conclude_actions_confirm_button").performClick()
            composeRule.waitUntilMissingText("Fatte (1)")
            composeRule.waitForText("Nessuna azione da fare")

            val repo = GlobalContext.get().get<ShoppingListRepository>()
            assertTrue("Nessuna azione deve restare in DB", runBlocking { repo.getActions().first() }.isEmpty())

            // Back di sistema da "Da fare" deve tornare a "Spesa"
            scenario.onActivity { activity ->
                activity.onBackPressedDispatcher.onBackPressed()
            }
            composeRule.waitForText("Spesa (0)")
        }
    }

    @Test
    fun test04_voiceFlow_endToEnd_conversationalAdd_and_declineCancel() {
        val fakeTts = ScriptedE2ETtsGateway()
        val fakeStt = ScriptedE2EVoiceGateway(
            ArrayDeque(
                listOf(
                    // Sessione 1: aggiunta completa conversazionale
                    VoiceRecognitionResult.Success("aggiungi la pizza"),
                    VoiceRecognitionResult.Success("pizza surgelata"),
                    VoiceRecognitionResult.Success("due"),
                    VoiceRecognitionResult.Success("Buitoni"),
                    VoiceRecognitionResult.Success("salta"),
                    VoiceRecognitionResult.Success("sì"),
                    // Sessione 2: annullamento con "no" alla conferma finale
                    VoiceRecognitionResult.Success("aggiungi latte fresco"),
                    VoiceRecognitionResult.Success("uno"),
                    VoiceRecognitionResult.Success("salta"),
                    VoiceRecognitionResult.Success("no"),
                ),
            ),
        )
        val overrideModule = module {
            single<TextToSpeechGateway> { fakeTts }
            single<ConversationalVoiceGateway> { fakeStt }
            viewModel {
                VoiceAssistantViewModel(
                    dialogEngine = get(),
                    ttsGateway = fakeTts,
                    voiceGateway = fakeStt,
                    userAttributeRepository = getOrNull(),
                    antiEchoDelayMs = 0L,
                    postSaveCloseDelayMs = 0L,
                )
            }
        }

        GlobalContext.loadKoinModules(overrideModule)
        try {
            ActivityScenario.launch(MainActivity::class.java).use {
                composeRule.waitForText("Spesa (0)")
                Shadows.shadowOf(ApplicationProvider.getApplicationContext<android.app.Application>())
                    .grantPermissions(android.Manifest.permission.RECORD_AUDIO)

                // Sessione 1: Flusso completo pizza -> salta variante -> sì -> Aggiunto
                composeRule.onNodeWithContentDescription("Aggiungi prodotto con la voce. Pulsante.").performClick()
                composeRule.waitForCondition(8_000) {
                    composeRule.onAllNodesWithText("Spesa (1)").fetchSemanticsNodes().isNotEmpty()
                }
                composeRule.waitForText("Pizza Surgelata")
                composeRule.waitForText("Buitoni", substring = true)

                val items = runBlocking {
                    GlobalContext.get().get<ShoppingListRepository>().getActiveItems().first()
                }
                assertEquals(1, items.size)
                assertEquals("Pizza Surgelata", items.single().productName)
                assertEquals(2.0, items.single().quantity, 0.001)
                assertEquals(StandardUnit.PIECE, items.single().unit)
                assertEquals("Buitoni", items.single().brand)
                assertTrue(
                    "Deve pronunciare la conferma completa",
                    fakeTts.spoken.contains("Confermi di aggiungere Pizza Surgelata, 2 pezzi, Buitoni?"),
                )
                assertEquals("Aggiunto.", fakeTts.spoken.last())

                // Sessione 2: Latte Fresco declinato con "no" -> non aggiunge nulla
                val spokenBeforeDecline = fakeTts.spoken.size
                composeRule.onNodeWithContentDescription("Aggiungi prodotto con la voce. Pulsante.").performClick()
                composeRule.waitForCondition(8_000) {
                    fakeTts.spoken.drop(spokenBeforeDecline).any {
                        it.startsWith("Confermi di aggiungere Latte Fresco")
                    } &&
                        composeRule.onAllNodesWithText("Assistente vocale").fetchSemanticsNodes().isEmpty()
                }
                val afterDeclineItems = runBlocking {
                    GlobalContext.get().get<ShoppingListRepository>().getActiveItems().first()
                }
                assertEquals("Risposta no non deve aggiungere alcuna voce", 1, afterDeclineItems.size)
                assertFalse(
                    "Dopo 'no' non deve pronunciare Aggiunto",
                    fakeTts.spoken.drop(spokenBeforeDecline).contains("Aggiunto."),
                )
            }
        } finally {
            GlobalContext.loadKoinModules(listOf(domainModule, presentationModule))
        }
    }

    @Test
    fun test04b_voiceFlow_endToEnd_duplicateSum_and_uncategorizedNewProductHandoff() {
        val fakeTts = ScriptedE2ETtsGateway()
        val fakeStt = ScriptedE2EVoiceGateway(
            ArrayDeque(
                listOf(
                    // Sessione 1 (duplicato attivo compatibile su Pizza Surgelata)
                    VoiceRecognitionResult.Success("aggiungi 2 pizza surgelata"),
                    VoiceRecognitionResult.Success("Buitoni"),
                    VoiceRecognitionResult.Success("salta"),
                    VoiceRecognitionResult.Success("somma"),
                    // Sessione 2: apertura manuale esplicita dalla proposta vocale
                    VoiceRecognitionResult.Success("aggiungi 2 pacchi di burrata al tartufo"),
                    VoiceRecognitionResult.Success("a mano"),
                ),
            ),
        )
        val overrideModule = module {
            single<TextToSpeechGateway> { fakeTts }
            single<ConversationalVoiceGateway> { fakeStt }
            viewModel {
                VoiceAssistantViewModel(
                    dialogEngine = get(),
                    ttsGateway = fakeTts,
                    voiceGateway = fakeStt,
                    userAttributeRepository = getOrNull(),
                    antiEchoDelayMs = 0L,
                    postSaveCloseDelayMs = 0L,
                )
            }
        }

        GlobalContext.loadKoinModules(overrideModule)
        try {
            // Inserisce prima Pizza Surgelata con 1 pz nel DB reale
            val catalog = GlobalContext.get().get<CatalogRepository>()
            val shoppingRepo = GlobalContext.get().get<ShoppingListRepository>()
            val pizzaProduct = runBlocking {
                catalog.search("pizza surgelata").first().first { it.name.equals("Pizza Surgelata", ignoreCase = true) }
            }
            runBlocking {
                shoppingRepo.insert(
                    ShoppingItem(
                        productId = pizzaProduct.id,
                        quantity = 1.0,
                        unit = StandardUnit.PIECE,
                        productName = pizzaProduct.name,
                        level3Id = pizzaProduct.level3Id,
                    ),
                )
            }

            ActivityScenario.launch(MainActivity::class.java).use {
                composeRule.waitForText("Spesa (1)")
                Shadows.shadowOf(ApplicationProvider.getApplicationContext<android.app.Application>())
                    .grantPermissions(android.Manifest.permission.RECORD_AUDIO)

                // Sessione 1: Duplicato opzione A -> Somma -> "Aggiornato." -> 3 pz
                composeRule.onNodeWithContentDescription("Aggiungi prodotto con la voce. Pulsante.").performClick()
                composeRule.waitForCondition(8_000) {
                    fakeTts.spoken.contains("Aggiornato.") &&
                        composeRule.onAllNodesWithText("Assistente vocale").fetchSemanticsNodes().isEmpty()
                }
                val updatedItems = runBlocking { shoppingRepo.getActiveItems().first() }
                assertEquals(1, updatedItems.size)
                assertEquals(3.0, updatedItems.single().quantity, 0.001)
                assertEquals("Buitoni", updatedItems.single().brand)

                // Sessione 2: Prodotto mancante -> chiude assistente e apre direttamente NewProductForm
                composeRule.onNodeWithContentDescription("Aggiungi prodotto con la voce. Pulsante.").performClick()
                composeRule.waitForText("Nuovo prodotto")
                composeRule.waitForText("Burrata al tartufo")
                assertTrue(
                    "Deve avvisare vocalmente che il prodotto non è stato trovato",
                    fakeTts.spoken.any { it.contains("Non ho Burrata al tartufo") },
                )
            }
        } finally {
            GlobalContext.loadKoinModules(listOf(domainModule, presentationModule))
        }
    }

    private class ScriptedE2ETtsGateway : TextToSpeechGateway {
        private val _state = MutableStateFlow(TextToSpeechState())
        override val state: StateFlow<TextToSpeechState> = _state
        val spoken = mutableListOf<String>()

        override suspend fun speak(text: String): Boolean {
            if (_state.value.isMuted || text.isBlank()) return true
            spoken += text
            return true
        }

        override fun stop() = Unit
        override fun setMuted(muted: Boolean) {
            _state.value = _state.value.copy(isMuted = muted)
        }

        override fun shutdown() = Unit
    }

    private class ScriptedE2EVoiceGateway(
        private val responses: ArrayDeque<VoiceRecognitionResult>,
    ) : ConversationalVoiceGateway {
        private val _state = MutableStateFlow<VoiceRecognitionState>(VoiceRecognitionState.Idle)
        override val state: StateFlow<VoiceRecognitionState> = _state
        override val partialText = MutableStateFlow("")
        override val rmsLevel = MutableStateFlow(0f)
        override val isUsingFallback = MutableStateFlow(false)
        override val lastRecognitionResult = MutableStateFlow<VoiceRecognitionResult?>(null)

        override suspend fun startListening() = startListeningWithAntiEcho(0L)

        override suspend fun startListeningWithAntiEcho(antiEchoDelayMs: Long) {
            _state.value = VoiceRecognitionState.Listening
            val next = if (responses.isNotEmpty()) responses.removeFirst() else VoiceRecognitionResult.NoSpeech
            lastRecognitionResult.value = next
            _state.value = when (next) {
                is VoiceRecognitionResult.Success -> VoiceRecognitionState.Result(next.text)
                is VoiceRecognitionResult.Error -> VoiceRecognitionState.Error(next.code, next.message)
                VoiceRecognitionResult.NoSpeech -> VoiceRecognitionState.Error(ErrorCode.AUDIO_ERROR, "Silenzio")
                VoiceRecognitionResult.Cancelled -> VoiceRecognitionState.Idle
            }
        }

        override fun stopListening() {
            _state.value = VoiceRecognitionState.Idle
        }

        override fun reset() {
            _state.value = VoiceRecognitionState.Idle
        }

        override fun destroy() = Unit
    }

    @Test
    fun test05_newProduct_newLevel3_and_settingsUserDataManagement() {
        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.waitForText("Spesa (0)")

            // Apre ricerca e crea nuovo prodotto + nuovo Livello 3
            composeRule.onNodeWithContentDescription("Aggiungi voce").performClick()
            composeRule.waitForText("Cerca prodotto")
            composeRule.onNode(hasSetTextAction()).performTextInput("Quinoa arcobaleno")
            composeRule.waitForText("Non trovi il prodotto? Aggiungilo al catalogo")
            composeRule.onNodeWithText("Non trovi il prodotto? Aggiungilo al catalogo").performClick()

            composeRule.waitForText("Nuovo prodotto")
            composeRule.waitForCondition {
                composeRule.onAllNodesWithText("Modifica categoria").fetchSemanticsNodes().isNotEmpty() ||
                    composeRule.onAllNodesWithText("Livello 1 *").fetchSemanticsNodes().isNotEmpty()
            }
            if (composeRule.onAllNodesWithText("Livello 1 *").fetchSemanticsNodes().isEmpty()) {
                composeRule.onNodeWithText("Modifica categoria").performScrollTo().performClick()
            }
            composeRule.waitForText("Livello 1 *")
            // Seleziona Livello 1 -> Dispensa
            val dispensaBefore = composeRule.onAllNodesWithText("Dispensa").fetchSemanticsNodes().size
            composeRule.onNodeWithText("Livello 1 *").performScrollTo().performClick()
            composeRule.waitForCondition {
                composeRule.onAllNodesWithText("Dispensa").fetchSemanticsNodes().size > dispensaBefore ||
                    (dispensaBefore == 0 && composeRule.onAllNodesWithText("Dispensa").fetchSemanticsNodes().isNotEmpty())
            }
            composeRule.onAllNodesWithText("Dispensa").onLast().performClick()
            // Seleziona Livello 2 -> Pasta, riso e cereali
            val pastaBefore = composeRule.onAllNodesWithText("Pasta, riso e cereali").fetchSemanticsNodes().size
            composeRule.onNodeWithText("Livello 2 *").performScrollTo().performClick()
            composeRule.waitForCondition {
                composeRule.onAllNodesWithText("Pasta, riso e cereali").fetchSemanticsNodes().size > pastaBefore ||
                    (pastaBefore == 0 && composeRule.onAllNodesWithText("Pasta, riso e cereali").fetchSemanticsNodes().isNotEmpty())
            }
            composeRule.onAllNodesWithText("Pasta, riso e cereali").onLast().performClick()
            // Proponi nuovo Livello 3 -> "Cereali esotici"
            composeRule.onNodeWithText("Proponi nuovo Livello 3").performScrollTo().performClick()
            composeRule.waitForText("Nome nuovo Livello 3 *")
            composeRule.onNodeWithText("Nome nuovo Livello 3 *").performScrollTo().performTextInput("Cereali esotici")
            composeRule.onNodeWithText("Crea Livello 3").performScrollTo().performClick()
            composeRule.waitForText("Proponi nuovo Livello 3")

            composeRule.onNodeWithText("Crea prodotto").performScrollTo().performClick()
            // Passa automaticamente allo step 2
            composeRule.waitForText("Quantità e unità")
            composeRule.onNode(hasSetTextAction()).performTextInput("2")
            composeRule.onNodeWithText("Avanti").performClick()
            composeRule.waitForText("Attributi (opzionali)")
            composeRule.onAllNodes(hasSetTextAction())[0].performTextInput("MarcaCustomE2E")
            composeRule.onNodeWithText("Avanti").performClick()
            composeRule.waitForText("Riepilogo")
            composeRule.onNodeWithText("Aggiungi").performClick()
            composeRule.waitForText("Spesa (1)")
            composeRule.onNodeWithText("Quinoa arcobaleno").assertIsDisplayed()

            // Va in Impostazioni -> Le mie marche -> modifica inline MarcaCustomE2E ed elimina valore
            composeRule.onNodeWithContentDescription("Impostazioni").performClick()
            composeRule.waitForText("Impostazioni")
            composeRule.onNodeWithText("Le mie marche").performClick()
            composeRule.waitForText("Marcacustome2e", substring = true)

            composeRule.onNodeWithContentDescription("Modifica Marcacustome2e").performClick()
            composeRule.waitForText("Modifica valore")
            composeRule.onNode(hasSetTextAction()).performTextClearance()
            composeRule.onNode(hasSetTextAction()).performTextInput("Marcacustome2emod")
            composeRule.onNodeWithText("Salva").performClick()
            composeRule.waitUntilMissingText("Modifica valore")
            composeRule.waitForText("Marcacustome2emod", substring = true)

            composeRule.onNodeWithContentDescription("Elimina Marcacustome2emod").performClick()
            composeRule.waitForText("Elimina valore")
            composeRule.onNodeWithText("Elimina").performClick()
            composeRule.waitUntilMissingText("Marcacustome2emod")

            // Torna a Impostazioni -> I miei prodotti -> verifica apertura dialog modifica ed elimina Quinoa arcobaleno
            composeRule.onNodeWithContentDescription("Indietro").performClick()
            composeRule.waitForText("Impostazioni")
            composeRule.onNodeWithText("I miei prodotti").performClick()
            composeRule.waitForText("Quinoa arcobaleno")

            composeRule.onNodeWithContentDescription("Modifica Quinoa arcobaleno").performClick()
            composeRule.waitForText("Modifica prodotto")
            composeRule.onNodeWithText("Annulla").performClick()
            composeRule.waitUntilMissingText("Modifica prodotto")

            composeRule.onNodeWithContentDescription("Elimina Quinoa arcobaleno").performClick()
            composeRule.waitForText("Elimina prodotto")
            composeRule.onNodeWithText("Elimina").performClick()
            composeRule.waitForText("Nessun prodotto creato da te")

            // Torna alla lista attiva dopo eliminazione del prodotto dalle Impostazioni:
            // la voce già in lista conserva nome e categoria grazie allo snapshot su DB
            composeRule.onNodeWithContentDescription("Indietro").performClick()
            composeRule.onNodeWithContentDescription("Indietro").performClick()
            composeRule.waitForText("Spesa (1)")
            composeRule.onNodeWithText("Quinoa arcobaleno").assertIsDisplayed()
        }

        // Regressione Bug 3/4 (voce orfana): anche al riavvio di MainActivity/ActiveListViewModel,
        // la voce continua a mostrarsi regolarmente senza diventare "La tua lista è vuota".
        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.waitForText("Spesa (1)")
            composeRule.onNodeWithText("Quinoa arcobaleno").assertIsDisplayed()
            assertTrue(
                "La lista non deve risultare vuota dopo l'eliminazione del prodotto dal catalogo",
                composeRule.onAllNodesWithText("La tua lista è vuota").fetchSemanticsNodes().isEmpty(),
            )
        }
    }

    @Test
    fun test08_categoriaCompattaEChangeInPlace() {
        val catalog = GlobalContext.get().get<CatalogRepository>()
        val shopping = GlobalContext.get().get<ShoppingListRepository>()
        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.waitForText("Spesa (0)")
            composeRule.onNodeWithContentDescription("Aggiungi voce").performClick()
            composeRule.waitForText("Cerca prodotto")
            composeRule.onNode(hasSetTextAction()).performTextInput("fagiolini")
            composeRule.waitForText("Non trovi il prodotto? Aggiungilo al catalogo")
            composeRule.onNodeWithText("Non trovi il prodotto? Aggiungilo al catalogo").performClick()
            composeRule.waitForText("Ortofrutta › Ortaggi freschi › Legumi freschi")
            composeRule.onNodeWithText("Crea prodotto").performScrollTo().assertIsEnabled().performClick()
            composeRule.waitForText("Quantità e unità")
            composeRule.onNodeWithText("Avanti").performClick()
            composeRule.waitForText("Attributi (opzionali)")
            composeRule.onNodeWithText("Avanti").performClick()
            composeRule.waitForText("Riepilogo")
            composeRule.onNodeWithText("Aggiungi").performClick()
            composeRule.waitForText("Spesa (1)")
            composeRule.onNodeWithText("Fagiolini", ignoreCase = true).performClick()
            composeRule.waitForText("Quantità e unità")
            composeRule.onNodeWithText("Cambia categoria").performClick()
            composeRule.waitForText("Cambia categoria")
            composeRule.waitForContentDescription("Classifica dopo come Non alimentare")
            composeRule.onNodeWithContentDescription("Classifica dopo come Non alimentare")
                .performScrollTo().performClick()
            composeRule.onNodeWithText("Salva categoria").performScrollTo().performClick()
            composeRule.waitUntilMissingText("Salva categoria")
            val item = runBlocking { shopping.getActiveItems().first().single() }
            val product = runBlocking { catalog.getById(item.productId) }!!
            val parked = runBlocking { catalog.getTaxonomy().first() }
                .filterIsInstance<TaxonomyLevel.Level3>().first { it.name == "Non alimentari da classificare" }
            assertTrue(product.isUserDefined)
            assertEquals(parked.id, product.level3Id)
            assertEquals(parked.id, item.level3Id)
        }
    }

    @Test
    fun test09_voceCreaProdottoEIlCatalogoLoRiconosce() {
        val fakeTts = ScriptedE2ETtsGateway()
        val fakeStt = ScriptedE2EVoiceGateway(ArrayDeque(listOf(
            VoiceRecognitionResult.Success("aggiungi 500 grammi di fagiolini"),
            VoiceRecognitionResult.Success("sì"),
            VoiceRecognitionResult.Success("salta"),
            VoiceRecognitionResult.Success("salta"),
            VoiceRecognitionResult.Success("salta"),
            VoiceRecognitionResult.Success("sì"),
        )))
        val overrideModule = module {
            single<TextToSpeechGateway> { fakeTts }
            single<ConversationalVoiceGateway> { fakeStt }
            viewModel {
                VoiceAssistantViewModel(
                    dialogEngine = get(), ttsGateway = fakeTts, voiceGateway = fakeStt,
                    userAttributeRepository = getOrNull(), antiEchoDelayMs = 0L, postSaveCloseDelayMs = 0L,
                )
            }
        }
        GlobalContext.loadKoinModules(overrideModule)
        try {
            val catalog = GlobalContext.get().get<CatalogRepository>()
            val shopping = GlobalContext.get().get<ShoppingListRepository>()
            ActivityScenario.launch(MainActivity::class.java).use {
                composeRule.waitForText("Spesa (0)")
                Shadows.shadowOf(ApplicationProvider.getApplicationContext<android.app.Application>())
                    .grantPermissions(android.Manifest.permission.RECORD_AUDIO)
                composeRule.onNodeWithContentDescription("Aggiungi prodotto con la voce. Pulsante.").performClick()
                composeRule.waitForText("Spesa (1)", timeoutMillis = 15_000)
                val item = runBlocking { shopping.getActiveItems().first().single() }
                val product = runBlocking { catalog.getById(item.productId) }!!
                assertTrue(product.isUserDefined)
                assertTrue(fakeTts.spoken.any { it.contains("Lo aggiungo in") })
                val resolved = runBlocking {
                    ResolveVoiceProductUseCase(catalog)(ParsedCommand(productName = "fagiolini"))
                }
                assertTrue(resolved.products.any { it.id == product.id })
            }
        } finally {
            GlobalContext.loadKoinModules(listOf(domainModule, presentationModule))
        }
    }

    @Test
    @Suppress("DEPRECATION")
    fun test10_manifestNonRichiedeInternet() {
        val info = context.packageManager.getPackageInfo(
            context.packageName, android.content.pm.PackageManager.GET_PERMISSIONS,
        )
        assertFalse(info.requestedPermissions.orEmpty().contains(android.Manifest.permission.INTERNET))
    }

    @Test
    fun test06_shareAndImportRoundTrip_shoppingAndActions() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            composeRule.waitForText("Spesa (0)")

            // Popola sia una voce spesa che un'azione da fare
            addManualProductViaUi(
                searchQuery = "spaghetti",
                productExactName = "Spaghetti",
                quantity = "2",
                unitDisplayName = "kg",
                brand = "Barilla",
            )
            composeRule.onNodeWithContentDescription("Vai a Da fare").performClick()
            composeRule.onNodeWithContentDescription("Aggiungi azione").performClick()
            composeRule.waitForText("Aggiungi cosa da fare")
            repeat(5) { pumpMainLooperAndClock() }
            composeRule.onNode(hasSetTextAction()).performTextInput("Comprare batterie")
            composeRule.onNodeWithText("Urgente").performSemanticsAction(SemanticsActions.OnClick)
            composeRule.onNodeWithText("Casa").performSemanticsAction(SemanticsActions.OnClick)
            composeRule.onNodeWithText("Aggiungi").performSemanticsAction(SemanticsActions.OnClick)
            composeRule.waitForText("Da fare (1)")

            // Condividi -> Entrambe
            composeRule.onNodeWithContentDescription("Condividi lista").performClick()
            composeRule.waitForText("Entrambe (2)")
            composeRule.onNodeWithText("Entrambe (2)").performClick()
            composeRule.onNodeWithTag("share_dialog_confirm").performClick()

            var chooser: Intent? = null
            composeRule.waitForCondition(5_000) {
                scenario.onActivity { activity ->
                    val started = Shadows.shadowOf(activity).nextStartedActivity
                    if (started != null) chooser = started
                }
                chooser != null
            }
            assertNotNull("Chooser di condivisione avviato", chooser)
            val inner = chooser!!.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
            val sharedText = inner?.getStringExtra(Intent.EXTRA_TEXT)
            assertNotNull("Testo condiviso presente", sharedText)
            assertTrue("Contiene blocco [DA FARE]", sharedText!!.contains("[DA FARE]"))
            assertTrue("Contiene Spaghetti", sharedText!!.contains("Spaghetti"))
            assertTrue("Contiene Comprare batterie", sharedText!!.contains("Comprare batterie"))

            // Pulisci le voci dal DB per testare il round-trip importazione
            val shoppingRepo = GlobalContext.get().get<ShoppingListRepository>()
            runBlocking {
                shoppingRepo.getActiveItems().first().forEach { shoppingRepo.delete(it.id) }
                shoppingRepo.getActions().first().forEach { shoppingRepo.deleteAction(it.id) }
            }
            composeRule.waitForText("Da fare (0)")

            // Vai in Impostazioni -> Importa lista -> incolla e importa
            composeRule.onNodeWithContentDescription("Impostazioni").performClick()
            composeRule.waitForText("Importa lista")
            composeRule.onNodeWithText("Importa lista").performClick()
            composeRule.waitForText("Analizza e importa")

            composeRule.onNode(hasSetTextAction()).performTextInput(sharedText!!)
            composeRule.onNodeWithText("Analizza e importa").performClick()

            composeRule.waitForText("Anteprima importazione")
            composeRule.onNodeWithText("Prodotti da importare: 1.").assertIsDisplayed()
            composeRule.onNodeWithText("Azioni da importare: 1.").assertIsDisplayed()
            composeRule.onNodeWithText("Importa 1 prodotto e 1 azione").performClick()
            composeRule.waitForText("Importazione completata", substring = true)

            composeRule.onNodeWithContentDescription("Indietro").performClick()
            composeRule.onNodeWithContentDescription("Indietro").performClick()
            // Verifica che la pagina corrente Da fare sia preservata e abbia 1 azione, e Spesa abbia 1 voce
            composeRule.waitForText("Da fare (1)")
            composeRule.onNodeWithText("Comprare batterie").assertIsDisplayed()
            composeRule.onNodeWithContentDescription("Torna a Spesa").performClick()
            composeRule.waitForText("Spesa (1)")
            composeRule.onNodeWithText("Spaghetti").assertIsDisplayed()
        }
    }

    @Test
    fun test07_regressionChecksForAllFixedBugs() {
        val catalogRepo = GlobalContext.get().get<CatalogRepository>()
        val shoppingRepo = GlobalContext.get().get<ShoppingListRepository>()
        val historyRepo = GlobalContext.get().get<HistoryRepository>()
        val rulesRepo = GlobalContext.get().get<LearnedRulesRepository>()

        // BUG 1: ProductUnitResolver supporta i nomi tassonomici reali e priorità L1 non-food -> keyword -> food
        val yogurt = runBlocking { catalogRepo.search("yogurt").first() }
            .first { it.level3Name?.contains("Yogurt", ignoreCase = true) == true }
        assertEquals(
            "Yogurt deve risolvere g/kg/conf/pz",
            listOf(StandardUnit.GRAM, StandardUnit.KILOGRAM, StandardUnit.PACKAGE, StandardUnit.PIECE, StandardUnit.PACK),
            ProductUnitResolver.forProduct(yogurt),
        )

        val bistecca = runBlocking { catalogRepo.search("bistecca").first() }
            .first { it.level1Name == "Carne e salumi" }
        assertEquals(
            "Bistecca deve risolvere kg/g/conf/pz",
            listOf(StandardUnit.KILOGRAM, StandardUnit.GRAM, StandardUnit.PACKAGE, StandardUnit.PIECE, StandardUnit.PACK),
            ProductUnitResolver.forProduct(bistecca),
        )

        val caffeSample = runBlocking { catalogRepo.search("caffe").first() }
            .first { it.name == "Caffè" }
        assertEquals(
            "Caffè deve risolvere g/kg/conf/pz nonostante L1=Bevande",
            listOf(StandardUnit.GRAM, StandardUnit.KILOGRAM, StandardUnit.PACKAGE, StandardUnit.PIECE, StandardUnit.PACK),
            ProductUnitResolver.forProduct(caffeSample),
        )

        val allTax = runBlocking { catalogRepo.getTaxonomy().first() }
        val l3Ids = allTax.filterIsInstance<TaxonomyLevel.Level3>().map { it.id }
        val allProducts = runBlocking { l3Ids.flatMap { catalogRepo.getByLevel3(it) } }
        val missingPiece = allProducts.filter { !ProductUnitResolver.forProduct(it).contains(StandardUnit.PIECE) }
        assertTrue(
            "Tutti i prodotti del catalogo devono supportare StandardUnit.PIECE: ${missingPiece.map { it.name }}",
            missingPiece.isEmpty(),
        )
        val foodUnexpectedPieceOnly = allProducts.filter { product ->
            (product.level1Name in setOf("Carne e salumi", "Pesce e frutti di mare") ||
                product.level3Name == "Yogurt e skyr") &&
                ProductUnitResolver.forProduct(product) == listOf(StandardUnit.PIECE)
        }
        assertTrue(
            "Carne, pesce e yogurt non devono ricadere su solo [PIECE]: ${foodUnexpectedPieceOnly.map { it.name }}",
            foodUnexpectedPieceOnly.isEmpty(),
        )

        // BUG 2: AttributeSection usa level3Name -> Parmigiano Reggiano espone Conservazione nello step 3
        val parmigiano = runBlocking { catalogRepo.search("parmigiano").first() }
            .first { it.name.contains("Parmigiano", ignoreCase = true) }
        val parmigianoAttributes = ProductAttribute.forLevel3(
            parmigiano.level3Id,
            parmigiano.level3Name.orEmpty(),
        )
        assertTrue(
            "Parmigiano Reggiano (${parmigiano.level3Name}) deve avere hasCondition = true",
            parmigianoAttributes.hasCondition,
        )

        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.waitForText("Spesa (0)")
            composeRule.onNodeWithContentDescription("Aggiungi voce").performClick()
            composeRule.waitForText("Cerca prodotto")
            composeRule.onNode(hasSetTextAction()).performTextInput("parmigiano")
            composeRule.waitForText(parmigiano.name)
            composeRule.onAllNodesWithText(parmigiano.name).onFirst().performClick()
            composeRule.waitForText("Quantità e unità")
            composeRule.onNodeWithText("Avanti").performClick()
            composeRule.waitForText("Attributi (opzionali)")
            composeRule.onNodeWithText("Conservazione").assertIsDisplayed()
        }

        clearMutableDatabaseTables()

        // BUG 3 (Undo eliminazione voce): ActiveListViewModel.DeleteItem espone snackbar e UndoDelete ripristina
        val vm = ActiveListViewModel(shoppingRepo, catalogRepo, rulesRepo)
        val vmCollector = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main).launch {
            vm.uiState.collect {}
        }
        val mela = runBlocking { catalogRepo.search("mela").first() }.first { it.name == "Mela Golden" }
        try {
            val item = ShoppingItem(
                id = "del-item-1",
                productId = mela.id,
                quantity = 1.0,
                unit = StandardUnit.KILOGRAM,
                productName = mela.name,
                level3Id = mela.level3Id,
            )
            runBlocking { shoppingRepo.insert(item) }
            composeRule.waitForCondition(5_000) {
                vm.uiState.value.activeCount == 1
            }

            vm.onEvent(it.togo.app.presentation.activelist.UiEvent.DeleteItem("del-item-1"))
            composeRule.waitForCondition(5_000) {
                vm.uiState.value.itemDeleteUndoMessage != null && vm.uiState.value.activeCount == 0
            }
            assertEquals("Voce eliminata", vm.uiState.value.itemDeleteUndoMessage)
            assertEquals(1, vm.uiState.value.itemDeleteUndoCounter)

            vm.onEvent(it.togo.app.presentation.activelist.UiEvent.UndoDelete)
            composeRule.waitForCondition(5_000) {
                vm.uiState.value.activeCount == 1 && vm.uiState.value.itemDeleteUndoMessage == null
            }
        } finally {
            vmCollector.cancel()
        }

        // BUG 4 (History accent-fold): HistoryViewModel trova Caffè cercando "caffe"
        val caffe = runBlocking { catalogRepo.search("caffe").first() }.first { it.name.contains("Caffè") }
        runBlocking {
            historyRepo.insert(
                HistoricalItem(
                    id = "hist-accent",
                    productId = caffe.id,
                    lastQuantity = 1.0,
                    lastUnit = StandardUnit.GRAM,
                    purchasedAt = System.currentTimeMillis(),
                    purchaseCount = 1,
                    productName = caffe.name,
                )
            )
        }
        val historyVm = HistoryViewModel(historyRepo, catalogRepo, shoppingRepo)
        val histCollector = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main).launch {
            historyVm.uiState.collect {}
        }
        try {
            composeRule.waitForCondition(5_000) {
                historyVm.uiState.value.items.isNotEmpty()
            }
            historyVm.onSearchQueryChange("caffe")
            composeRule.waitForCondition(5_000) {
                historyVm.uiState.value.filteredItems.any { it.id == "hist-accent" }
            }
            assertTrue(
                "Ricerca 'caffe' nello Storico deve trovare '${caffe.name}'",
                historyVm.uiState.value.filteredItems.any { it.id == "hist-accent" },
            )
        } finally {
            histCollector.cancel()
        }

        clearMutableDatabaseTables()

        // BUG 5: CategoryCorrection + LearnedRule + AssignCanonicalCategoryUseCase spostano la voce sotto BEVANDE
        // sia in ActiveListScreen sia nell'export ShareListUseCase
        val acquaNaturaleL3 = allTax.filterIsInstance<TaxonomyLevel.Level3>()
            .first { it.name == "Acqua naturale" }
        val acquaL2 = allTax.filterIsInstance<TaxonomyLevel.Level2>()
            .first { it.id == acquaNaturaleL3.level2Id }
        val addVm = AddItemViewModel(
            catalogRepository = catalogRepo,
            shoppingRepository = shoppingRepo,
            createProductUseCase = GlobalContext.get().get<CreateCanonicalProductUseCase>(),
            createLevel3UseCase = GlobalContext.get().get<CreateUserLevel3UseCase>(),
            correctCategoryUseCase = GlobalContext.get().get<CorrectCategoryUseCase>(),
            userAttributeRepository = GlobalContext.get().get<UserAttributeRepository>(),
            assignCategoryUseCase = GlobalContext.get().get<AssignCanonicalCategoryUseCase>(),
        )
        val uiCollector = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main).launch {
            addVm.uiState.collect {}
        }
        try {
            val taxDeadline = System.currentTimeMillis() + 5_000
            while (addVm.uiState.value.taxonomy.isEmpty() && System.currentTimeMillis() < taxDeadline) {
                pumpMainLooperAndClock()
                Thread.sleep(25)
            }
            addVm.onEvent(AddItemUiEvent.ProductSelected(mela))
            addVm.onEvent(AddItemUiEvent.NextStep)
            addVm.onEvent(AddItemUiEvent.NextStep)
            addVm.onEvent(AddItemUiEvent.ShowCategoryCorrection)
            addVm.onEvent(AddItemUiEvent.CategoryCorrectionLevel1Selected(acquaL2.level1Id))
            addVm.onEvent(AddItemUiEvent.CategoryCorrectionLevel2Selected(acquaL2.id))
            addVm.onEvent(AddItemUiEvent.CategoryCorrectionLevel3Selected(acquaNaturaleL3.id))
            addVm.onEvent(AddItemUiEvent.CategoryCorrectionExpressionChanged("mela golden"))
            addVm.onEvent(AddItemUiEvent.ApplyCategoryCorrection)
            val corrDeadline = System.currentTimeMillis() + 5_000
            while (addVm.uiState.value.pendingCategoryCorrection == null && System.currentTimeMillis() < corrDeadline) {
                pumpMainLooperAndClock()
                Thread.sleep(25)
            }
            addVm.onEvent(AddItemUiEvent.ConfirmRememberCategory)
            val msgDeadline = System.currentTimeMillis() + 5_000
            while (addVm.uiState.value.categoryCorrectionMessage == null && System.currentTimeMillis() < msgDeadline) {
                pumpMainLooperAndClock()
                Thread.sleep(25)
            }
            assertEquals("Regola appresa salvata", addVm.uiState.value.categoryCorrectionMessage)
            assertTrue("correctedCategoryPath mostra Bevande", addVm.uiState.value.correctedCategoryPath?.contains("Bevande") == true)
            addVm.onEvent(AddItemUiEvent.Confirm)
            val itemDeadline = System.currentTimeMillis() + 5_000
            while (runBlocking { shoppingRepo.getActiveItems().first() }.isEmpty() && System.currentTimeMillis() < itemDeadline) {
                pumpMainLooperAndClock()
                Thread.sleep(25)
            }
        } finally {
            uiCollector.cancel()
        }

        // Verifica su MainActivity reale: la voce ora compare sotto BEVANDE (non ORTOFRUTTA)
        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.waitForText("Spesa (1)")
            composeRule.onNodeWithText("BEVANDE").assertIsDisplayed()
            assertTrue(
                "Mela Golden non deve comparire sotto ORTOFRUTTA dopo correzione",
                composeRule.onAllNodesWithText("ORTOFRUTTA").fetchSemanticsNodes().isEmpty(),
            )
            assertTrue("Regola salvata in DB", runBlocking { rulesRepo.getAll().first() }.isNotEmpty())

            val shareIntent = runBlocking {
                ShareListUseCase(shoppingRepo, catalogRepo).invoke(ShareListUseCase.Part.SHOPPING)
            }
            val sharedText = shareIntent?.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
            assertTrue("ShareListUseCase deve esportare Mela Golden sotto [BEVANDE]: $sharedText", sharedText.contains("[BEVANDE]"))
            assertFalse("ShareListUseCase non deve esportare [ORTOFRUTTA]: $sharedText", sharedText.contains("[ORTOFRUTTA]"))
        }
    }
}
