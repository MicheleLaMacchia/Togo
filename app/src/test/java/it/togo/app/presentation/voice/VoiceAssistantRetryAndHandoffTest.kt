package it.togo.app.presentation.voice

import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import it.togo.app.domain.model.CanonicalProduct
import it.togo.app.domain.model.CatalogCategoryResult
import it.togo.app.domain.model.StandardUnit
import it.togo.app.domain.model.TaxonomyLevel
import it.togo.app.domain.parser.VoiceCommandParser
import it.togo.app.domain.repository.CatalogRepository
import it.togo.app.domain.repository.ShoppingListRepository
import it.togo.app.domain.usecase.ResolveShoppingItemDuplicateUseCase
import it.togo.app.domain.usecase.ResolveVoiceProductUseCase
import it.togo.app.domain.voice.ConversationalVoiceGateway
import it.togo.app.domain.voice.TextToSpeechGateway
import it.togo.app.domain.voice.TextToSpeechState
import it.togo.app.domain.voice.VoiceDialogEngine
import it.togo.app.domain.voice.VoiceDialogStep
import it.togo.app.domain.voice.VoiceRecognitionResult
import it.togo.app.domain.voice.VoiceRecognitionState
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class VoiceAssistantRetryAndHandoffTest {

    private val mele = CanonicalProduct(
        id = 1L,
        name = "Mele",
        level3Id = 10L,
        compatibleUnits = listOf(StandardUnit.KILOGRAM, StandardUnit.PIECE),
    )

    @Before
    fun setup() {
        Dispatchers.setMain(Dispatchers.Unconfined)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createEngine(products: List<CanonicalProduct> = listOf(mele)): VoiceDialogEngine {
        val catalogRepo = object : CatalogRepository {
            override fun search(query: String): Flow<List<CanonicalProduct>> =
                flowOf(products.filter { it.name.contains(query.trim(), ignoreCase = true) })

            override fun searchCategories(query: String): Flow<List<CatalogCategoryResult>> =
                flowOf(emptyList())

            override suspend fun getById(id: Long): CanonicalProduct? = products.firstOrNull { it.id == id }
            override fun getTaxonomy(): Flow<List<TaxonomyLevel>> = flowOf(emptyList())
        }
        val shoppingRepo = mockk<ShoppingListRepository>(relaxed = true)
        val parser = VoiceCommandParser()
        return VoiceDialogEngine(
            commandParser = parser,
            resolveVoiceProductUseCase = ResolveVoiceProductUseCase(catalogRepo),
            resolveDuplicateUseCase = ResolveShoppingItemDuplicateUseCase(shoppingRepo),
        )
    }

    private fun createTts(): TextToSpeechGateway {
        val tts = mockk<TextToSpeechGateway>(relaxed = true)
        every { tts.state } returns MutableStateFlow(TextToSpeechState())
        coEvery { tts.speak(any()) } returns true
        return tts
    }

    @Test
    fun `onRetryListening applica antiEchoDelayMs di 180ms dopo pausa su prompt vocale`() = runBlocking {
        val voice = FakeControllableGateway()
        val vm = VoiceAssistantViewModel(
            dialogEngine = createEngine(),
            ttsGateway = createTts(),
            voiceGateway = voice,
            antiEchoDelayMs = 180L,
            postSaveCloseDelayMs = 0L,
        )

        vm.startSession()
        waitUntil { voice.listeningCount == 1 }
        // Pronuncia prodotto per avanzare ad AskingBrand, poi supera maxRetriesPerStep (2) per entrare in RetryPaused
        voice.emitResult("2 mele")
        waitUntil { vm.uiState.value.snapshot.step is VoiceDialogStep.AskingBrand }
        waitUntil { voice.listeningCount == 2 }
        voice.emitNoSpeech()
        waitUntil { voice.listeningCount == 3 }
        voice.emitNoSpeech()
        waitUntil { voice.listeningCount == 4 }
        voice.emitNoSpeech()
        waitUntil { vm.uiState.value.snapshot.step is VoiceDialogStep.RetryPaused }

        val beforeRetryCalls = voice.recordedDelays.size
        vm.onRetryListening()
        waitUntil { voice.recordedDelays.size > beforeRetryCalls }

        assertEquals(180L, voice.recordedDelays.last())
    }

    @Test
    fun `onOpenManualInput con prodotto selezionato imposta openNewProductForm false`() = runBlocking {
        val voice = FakeControllableGateway()
        val vm = VoiceAssistantViewModel(
            dialogEngine = createEngine(listOf(mele)),
            ttsGateway = createTts(),
            voiceGateway = voice,
            antiEchoDelayMs = 0L,
            postSaveCloseDelayMs = 0L,
        )
        val handoffDeferred = async(start = CoroutineStart.UNDISPATCHED) { vm.manualHandoff.first() }

        vm.startSession()
        waitUntil { voice.listeningCount == 1 }
        voice.emitResult("2 mele")
        waitUntil { vm.uiState.value.snapshot.selectedProduct?.id == mele.id }

        vm.onOpenManualInput()
        val handoff = handoffDeferred.await()

        assertFalse(handoff.openNewProductForm)
        assertEquals("mele", handoff.command.productName.lowercase())
    }

    @Test
    fun `onOpenManualInput senza prodotto selezionato imposta openNewProductForm true`() = runBlocking {
        val voice = FakeControllableGateway()
        val vm = VoiceAssistantViewModel(
            dialogEngine = createEngine(emptyList()),
            ttsGateway = createTts(),
            voiceGateway = voice,
            antiEchoDelayMs = 0L,
            postSaveCloseDelayMs = 0L,
        )
        val handoffDeferred = async(start = CoroutineStart.UNDISPATCHED) { vm.manualHandoff.first() }

        vm.startSession()
        waitUntil { voice.listeningCount == 1 }
        voice.emitResult("prodotto sconosciuto")
        waitUntil { vm.uiState.value.snapshot.step is VoiceDialogStep.CategorizingNewProduct }
        vm.onOpenManualInput()
        val handoff = handoffDeferred.await()

        assertTrue(handoff.openNewProductForm)
    }

    private suspend fun waitUntil(condition: () -> Boolean) {
        var guard = 0
        while (!condition() && guard++ < 200) {
            delay(10)
        }
        assertTrue("Condition timed out", condition())
    }

    private class FakeControllableGateway : ConversationalVoiceGateway {
        private val _state = MutableStateFlow<VoiceRecognitionState>(VoiceRecognitionState.Idle)
        override val state: StateFlow<VoiceRecognitionState> = _state
        override val partialText: StateFlow<String> = MutableStateFlow("")
        override val rmsLevel: StateFlow<Float> = MutableStateFlow(0f)
        override val isUsingFallback: StateFlow<Boolean> = MutableStateFlow(false)
        private val _lastResult = MutableStateFlow<VoiceRecognitionResult?>(null)
        override val lastRecognitionResult: StateFlow<VoiceRecognitionResult?> = _lastResult

        var listeningCount = 0
        val recordedDelays = mutableListOf<Long>()

        override suspend fun startListening() = startListeningWithAntiEcho(0L)

        override suspend fun startListeningWithAntiEcho(antiEchoDelayMs: Long) {
            listeningCount++
            recordedDelays += antiEchoDelayMs
            _state.value = VoiceRecognitionState.Listening
        }

        fun emitResult(text: String) {
            val res = VoiceRecognitionResult.Success(text)
            _lastResult.value = res
            _state.value = VoiceRecognitionState.Result(text)
        }

        fun emitNoSpeech() {
            _lastResult.value = VoiceRecognitionResult.NoSpeech
            _state.value = VoiceRecognitionState.Idle
        }

        override fun stopListening() {
            _state.value = VoiceRecognitionState.Idle
        }

        override fun reset() {
            _lastResult.value = null
            _state.value = VoiceRecognitionState.Idle
        }

        override fun destroy() = Unit
    }
}
