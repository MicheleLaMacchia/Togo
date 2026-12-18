package it.togo.app.presentation.voice

import it.togo.app.domain.model.CanonicalProduct
import it.togo.app.domain.model.CatalogCategoryResult
import it.togo.app.domain.model.RenameUserAttributeResult
import it.togo.app.domain.model.ResolutionOption
import it.togo.app.domain.model.ShoppingItem
import it.togo.app.domain.model.StandardUnit
import it.togo.app.domain.model.TaxonomyLevel
import it.togo.app.domain.model.UserAttribute
import it.togo.app.domain.model.UserAttributeType
import it.togo.app.domain.parser.VoiceCommandParser
import it.togo.app.domain.repository.CatalogRepository
import it.togo.app.domain.repository.ShoppingListRepository
import it.togo.app.domain.repository.UserAttributeRepository
import it.togo.app.domain.usecase.ResolveShoppingItemDuplicateUseCase
import it.togo.app.domain.usecase.ResolveVoiceProductUseCase
import it.togo.app.domain.voice.ConversationalVoiceGateway
import it.togo.app.domain.voice.TextToSpeechGateway
import it.togo.app.domain.voice.TextToSpeechState
import it.togo.app.domain.voice.VoiceDialogEngine
import it.togo.app.domain.voice.VoiceDialogStep
import it.togo.app.domain.voice.VoiceRecognitionResult
import it.togo.app.domain.voice.VoiceRecognitionState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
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
import java.util.concurrent.Executors

@OptIn(ExperimentalCoroutinesApi::class)
class VoiceAssistantViewModelTest {

    private val mainDispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val pizzaSurgelata = CanonicalProduct(101L, "Pizza Surgelata", 10L, level3Name = "Pizze e focacce")
    private val basePizza = CanonicalProduct(102L, "Base per pizza", 10L, level3Name = "Pizze e focacce")
    private val preparatoPizza = CanonicalProduct(103L, "Preparato per pizza", 11L, level3Name = "Preparati per pane, pizza e dolci")

    @Before
    fun setup() {
        Dispatchers.setMain(mainDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        mainDispatcher.close()
    }

    @Test
    fun `flusso vocale completo orchestra TTS poi buffer anti-eco e salva voce in lista`() = runBlocking {
        val timeline = mutableListOf<String>()
        val shoppingRepo = FakeShoppingRepo()
        val attrRepo = FakeAttrRepo()
        val tts = RecordingTtsGateway(timeline)
        val stt = ScriptedConversationalGateway(
            timeline = timeline,
            responses = ArrayDeque(
                listOf(
                    VoiceRecognitionResult.Success("aggiungi la pizza"),
                    VoiceRecognitionResult.Success("la prima"),
                    VoiceRecognitionResult.Success("due"),
                    VoiceRecognitionResult.Success("Buitoni"),
                    VoiceRecognitionResult.Success("salta"),
                    VoiceRecognitionResult.Success("sì"),
                ),
            ),
        )
        val vm = createViewModel(
            catalog = listOf(pizzaSurgelata, basePizza, preparatoPizza),
            shoppingRepo = shoppingRepo,
            attrRepo = attrRepo,
            tts = tts,
            stt = stt,
        )

        vm.startSession()
        waitUntil { !vm.uiState.value.isVisible }

        assertEquals(1, shoppingRepo.items.size)
        val item = shoppingRepo.items.single()
        assertEquals("Pizza Surgelata", item.productName)
        assertEquals(2.0, item.quantity, 0.001)
        assertEquals(StandardUnit.PIECE, item.unit)
        assertEquals("Buitoni", item.brand)

        // Il microfono di turno 1 parte senza anti-eco (0ms); tutti i turni post-TTS ricevono 180ms
        assertEquals(listOf(0L, 180L, 180L, 180L, 180L, 180L), stt.recordedDelays)
        // Verifica mutua esclusione: mai STT prima di TTS_END
        assertTrue(tts.spokenTexts.any { it == "Confermi di aggiungere Pizza Surgelata, 2 pezzi, Buitoni?" })
        assertEquals("Aggiunto.", tts.spokenTexts.last())
        assertTrue(timeline.indexOf("STT_START:0") < timeline.indexOf("TTS_START:0"))
    }

    @Test
    fun `prodotto non trovato apre il form solo dopo a mano`() = runBlocking {
        val stt = ScriptedConversationalGateway(
            timeline = mutableListOf(),
            responses = ArrayDeque(
                listOf(
                    VoiceRecognitionResult.Success("aggiungi 2 pacchi di burrata al tartufo"),
                    VoiceRecognitionResult.Success("a mano"),
                ),
            ),
        )
        val vm = createViewModel(
            catalog = listOf(pizzaSurgelata),
            stt = stt,
        )

        val handoffDeferred = async(start = CoroutineStart.UNDISPATCHED) { vm.manualHandoff.first() }
        vm.startSession()
        val handoff = handoffDeferred.await()

        assertTrue(handoff.openNewProductForm)
        assertEquals("Burrata al tartufo", handoff.command.productName)
        assertEquals(2.0, handoff.command.quantity!!, 0.001)
        assertEquals(StandardUnit.PACK, handoff.command.unit)
        waitUntil { !vm.uiState.value.isVisible }
    }

    @Test
    fun `toggleMute salta TTS e azione touch onCancel chiude la sessione senza salvare`() = runBlocking {
        val shoppingRepo = FakeShoppingRepo()
        val tts = RecordingTtsGateway(mutableListOf())
        val stt = HoldOpenVoiceGateway()
        val vm = createViewModel(
            catalog = listOf(pizzaSurgelata),
            shoppingRepo = shoppingRepo,
            tts = tts,
            stt = stt,
        )

        vm.startSession()
        waitUntil { stt.listeningCount == 1 }

        vm.toggleMute()
        assertTrue(vm.uiState.value.isMuted)

        stt.emitResult("aggiungi pizza surgelata")
        waitUntil { vm.uiState.value.snapshot.step is VoiceDialogStep.AskingQuantity }

        // Da muto, askQuantityPrompt NON viene inviato a speak()
        assertTrue(tts.spokenTexts.isEmpty())

        vm.onCancel()
        assertFalse(vm.uiState.value.isVisible)
        assertEquals(VoiceDialogStep.Cancelled, vm.uiState.value.snapshot.step)
        assertTrue(shoppingRepo.items.isEmpty())
    }

    private fun createViewModel(
        catalog: List<CanonicalProduct>,
        shoppingRepo: FakeShoppingRepo = FakeShoppingRepo(),
        attrRepo: FakeAttrRepo = FakeAttrRepo(),
        tts: TextToSpeechGateway = RecordingTtsGateway(mutableListOf()),
        stt: ConversationalVoiceGateway,
    ): VoiceAssistantViewModel {
        val cmdParser = VoiceCommandParser()
        val resolveDuplicate = ResolveShoppingItemDuplicateUseCase(shoppingRepo, attrRepo)
        val engine = VoiceDialogEngine(
            commandParser = cmdParser,
            resolveVoiceProductUseCase = ResolveVoiceProductUseCase(FakeCatalogRepo(catalog)),
            resolveDuplicateUseCase = resolveDuplicate,
        )
        return VoiceAssistantViewModel(
            dialogEngine = engine,
            ttsGateway = tts,
            voiceGateway = stt,
            userAttributeRepository = attrRepo,
            antiEchoDelayMs = 180L,
            postSaveCloseDelayMs = 0L,
        )
    }

    private suspend fun waitUntil(condition: () -> Boolean) {
        var guard = 0
        while (!condition() && guard++ < 200) {
            delay(10)
        }
        assertTrue("Timeout attesa condizione ViewModel", condition())
    }

    private class RecordingTtsGateway(
        private val timeline: MutableList<String>,
    ) : TextToSpeechGateway {
        private val _state = MutableStateFlow(TextToSpeechState())
        override val state: StateFlow<TextToSpeechState> = _state
        val spokenTexts = mutableListOf<String>()

        override suspend fun speak(text: String): Boolean {
            if (_state.value.isMuted || text.isBlank()) return true
            val idx = spokenTexts.size
            timeline += "TTS_START:$idx"
            _state.value = _state.value.copy(isSpeaking = true)
            spokenTexts += text
            delay(5)
            _state.value = _state.value.copy(isSpeaking = false)
            timeline += "TTS_END:$idx"
            return true
        }

        override fun stop() {
            _state.value = _state.value.copy(isSpeaking = false)
        }

        override fun setMuted(muted: Boolean) {
            _state.value = _state.value.copy(isMuted = muted, isSpeaking = if (muted) false else _state.value.isSpeaking)
        }

        override fun shutdown() = Unit
    }

    private class ScriptedConversationalGateway(
        private val timeline: MutableList<String>,
        private val responses: ArrayDeque<VoiceRecognitionResult>,
    ) : ConversationalVoiceGateway {
        private val _state = MutableStateFlow<VoiceRecognitionState>(VoiceRecognitionState.Idle)
        override val state: StateFlow<VoiceRecognitionState> = _state
        override val partialText = MutableStateFlow("")
        override val rmsLevel = MutableStateFlow(0f)
        override val isUsingFallback = MutableStateFlow(false)
        override val lastRecognitionResult = MutableStateFlow<VoiceRecognitionResult?>(null)
        val recordedDelays = mutableListOf<Long>()

        override suspend fun startListening() = startListeningWithAntiEcho(0L)

        override suspend fun startListeningWithAntiEcho(antiEchoDelayMs: Long) {
            val turn = recordedDelays.size
            recordedDelays += antiEchoDelayMs
            timeline += "STT_START:$turn"
            _state.value = VoiceRecognitionState.Listening
            val next = if (responses.isNotEmpty()) responses.removeFirst() else VoiceRecognitionResult.NoSpeech
            delay(5)
            lastRecognitionResult.value = next
            _state.value = when (next) {
                is VoiceRecognitionResult.Success -> VoiceRecognitionState.Result(next.text)
                is VoiceRecognitionResult.Error -> VoiceRecognitionState.Error(next.code, next.message)
                VoiceRecognitionResult.NoSpeech -> VoiceRecognitionState.Error(it.togo.app.domain.voice.ErrorCode.AUDIO_ERROR, "Silenzio")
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

    private class HoldOpenVoiceGateway : ConversationalVoiceGateway {
        private val _state = MutableStateFlow<VoiceRecognitionState>(VoiceRecognitionState.Idle)
        override val state: StateFlow<VoiceRecognitionState> = _state
        override val partialText = MutableStateFlow("")
        override val rmsLevel = MutableStateFlow(0f)
        override val isUsingFallback = MutableStateFlow(false)
        override val lastRecognitionResult = MutableStateFlow<VoiceRecognitionResult?>(null)
        var listeningCount = 0

        override suspend fun startListening() = startListeningWithAntiEcho(0L)

        override suspend fun startListeningWithAntiEcho(antiEchoDelayMs: Long) {
            listeningCount++
            _state.value = VoiceRecognitionState.Listening
        }

        fun emitResult(text: String) {
            val res = VoiceRecognitionResult.Success(text)
            lastRecognitionResult.value = res
            _state.value = VoiceRecognitionState.Result(text)
        }

        override fun stopListening() {
            _state.value = VoiceRecognitionState.Idle
        }

        override fun reset() {
            _state.value = VoiceRecognitionState.Idle
        }

        override fun destroy() = Unit
    }

    private class FakeCatalogRepo(private val products: List<CanonicalProduct>) : CatalogRepository {
        override fun search(query: String): Flow<List<CanonicalProduct>> =
            flowOf(products.filter { it.name.lowercase().contains(query.trim().lowercase()) })

        override fun searchCategories(query: String): Flow<List<CatalogCategoryResult>> = flowOf(emptyList())
        override suspend fun getById(id: Long): CanonicalProduct? = products.firstOrNull { it.id == id }
        override fun getTaxonomy(): Flow<List<TaxonomyLevel>> = flowOf(emptyList())
    }

    private class FakeShoppingRepo : ShoppingListRepository {
        val items = mutableListOf<ShoppingItem>()
        override fun getAllItems(): Flow<List<ShoppingItem>> = flowOf(items)
        override fun getActiveItems(): Flow<List<ShoppingItem>> = flowOf(items.filter { !it.isChecked })
        override fun getCheckedItems(): Flow<List<ShoppingItem>> = flowOf(items.filter { it.isChecked })
        override suspend fun insert(item: ShoppingItem) { items += item }
        override suspend fun update(item: ShoppingItem) {
            val idx = items.indexOfFirst { it.id == item.id }
            if (idx >= 0) items[idx] = item
        }

        override suspend fun delete(itemId: String) { items.removeAll { it.id == itemId } }
        override suspend fun getByProductId(productId: Long): ShoppingItem? =
            items.firstOrNull { it.productId == productId && !it.isChecked }

        override suspend fun checkout(checkedItemIds: List<String>): Boolean = true
    }

    private class FakeAttrRepo : UserAttributeRepository {
        override fun observe(type: UserAttributeType): Flow<List<UserAttribute>> = flowOf(emptyList())
        override suspend fun remember(type: UserAttributeType, rawValue: String) = Unit
        override suspend fun rename(id: Long, type: UserAttributeType, rawValue: String): RenameUserAttributeResult =
            RenameUserAttributeResult.Invalid

        override suspend fun delete(id: Long): Boolean = false
    }
}
