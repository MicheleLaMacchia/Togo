# Stato attuale rilevante (brownfield)

Fatti del codice verificati su branch `dev` (commit `f1c6e2f`, tag `1.1.0-dev`) il 2026-12-14 che vincolano la realizzazione di `SPEC-assistente-vocale`.

## Pipeline vocale attuale

- `AndroidVoiceRecognitionGateway` (`app/src/main/java/it/togo/app/data/voice/AndroidVoiceRecognitionGateway.kt`) implementa `VoiceRecognitionGateway` delegando one-shot a `RecognizerIntent.ACTION_RECOGNIZE_SPEECH` tramite `ActivityResultLauncher` registrato da `ActiveListScreen`. Non usa `SpeechRecognizer` né `TextToSpeech`.
- `ActiveListScreen` (`app/src/main/java/it/togo/app/presentation/activelist/ActiveListScreen.kt`) concatena due sheet separati: `VoiceBottomSheet` (conferma testo grezzo) → `VoiceConfirmationSheet` (conferma `ParsedCommand`) → `ActiveListViewModel.addVoiceCommand(command)`.
- `ActiveListViewModel.addVoiceCommand` (`app/src/main/java/it/togo/app/presentation/activelist/ActiveListViewModel.kt`) inserisce direttamente solo se `resolution.products.size == 1 && command.isComplete && quantity > 0 && unit != null && supportsUnit(product, unit)`; altrimenti emette `_voicePrefillRequest` che apre `AddItemBottomSheet`.
- `VoiceResiliencePolicy`, `VoiceErrorRecovery` e `VoiceFallbackHandler` (`domain/voice/`) esistono già e possono essere estesi o sostituiti coerentemente per gestire i retry per turno.
- `AndroidManifest.xml` (`app/src/main/AndroidManifest.xml`) dichiara solo `VIBRATE` e `RECORD_AUDIO`, senza `INTERNET`. Per Android 11+ (`targetSdk = 35`), se si usa `SpeechRecognizer` in-app conviene verificare se serve `<queries><intent><action android:name="android.speech.RecognitionService" /></intent></queries>` nel manifest per consentire `SpeechRecognizer.isRecognitionAvailable(context)` senza aggiunta di permessi di rete.

## Parser, unità di misura e attributi

- `VoiceCommandParser` (`app/src/main/java/it/togo/app/domain/parser/VoiceCommandParser.kt`):
  - rimuove `ACTION_VERBS_REGEX` e `PREPOSITIONS_REGEX`, ma **non rimuove gli articoli determinativi** (`il`, `lo`, `la`, `i`, `gli`, `le`, `l'`), causando il fallimento su frasi come `"aggiungi la pizza"`;
  - mappa numeri solo da `1` a `10` + `mezzo`/`mezza`, senza decine/centinaia (`50`, `100`, `200`, `500`) né forme composte (`uno e mezzo`);
  - non estrae marca né conservazione;
  - mappa `"vasetto|vasetti"` su `StandardUnit.POT` mentre `ItemRow.kt` (`StandardUnit.italianName`) rende `JAR` come `"vasetto"` e `POT` come `"pentola"`.
- `StandardUnit` (`app/src/main/java/it/togo/app/domain/model/StandardUnit.kt`) possiede 12 enum tra cui `PIECE("PC", "pz")`, più `isCompatibleWith` e `convert(quantity, to)` già pronti per la somma con conversione. Non serve un nuovo valore enum né una migrazione DB.
- `quantityLabel`, `formatQuantity` e `StandardUnit.italianName` vivono oggi come `internal` in `ItemRow.kt` (`presentation/activelist/ItemRow.kt`) e sono riusati da `HistoryScreen.kt`; vanno promossi nel layer `domain/` (o package condiviso) per riusarli sia in UI sia nel generatore di frasi TTS.
- `ProductUnitResolver` (`app/src/main/java/it/togo/app/domain/product/ProductUnitResolver.kt`):
  - i gruppi `weightBulk`, `weightSmall`, `volume`, `volumeBottle`, `volumeCan`, `jars`, `cans`, `rolls`, `volumeSmall` oggi **non includono** `StandardUnit.PIECE`. Aggiungere `PIECE` in coda a quei gruppi mantiene invariato il primo elemento (default del form manuale e test esistenti) e rende `PIECE` sempre valido ovunque;
  - `Pizza Surgelata` (`Surgelati > Pronti e impasti surgelati > Pizze e focacce`) oggi risolve `weightSmall` (`[GRAM, KILOGRAM, PACKAGE]`). Conviene aggiungere una regola L3 per `"pizze e focacce"` con `[PIECE, PACKAGE, GRAM]`.
- `ProductAttribute.forLevel3` (`app/src/main/java/it/togo/app/domain/model/ProductAttribute.kt`) usa ancora keyword parzialmente legate alla vecchia tassonomia (es. `Pizze e focacce` cade nel default solo `hasBrand = true`): va riallineato ai nomi L3 reali di `catalog.db` così anche variante e conservazione risultano coerenti.

## Catalogo, handoff manuale e duplicati

- `ResolveVoiceProductUseCase` (`app/src/main/java/it/togo/app/domain/usecase/ResolveVoiceProductUseCase.kt`) restituisce `VoiceProductResolution(query, products)` con 0, 1 o N candidati. In `catalog.db`, `"pizza"` restituisce 3 prodotti (`Pizza Surgelata`, `Base per pizza`, `Preparato per pizza`).
- `AddItemViewModel` (`app/src/main/java/it/togo/app/presentation/additem/AddItemViewModel.kt`) accetta già `initialVoiceCommand: ParsedCommand?` e apre `NewProductForm` tramite `AddItemUiEvent.ShowNewProductForm` (che legge `searchQuery` per precompilare `newProductName`). Per l'handoff vocale diretto al form di creazione basta passare un flag esplicito (es. `openNewProductForm: Boolean = false`) in `VoicePrefillRequest` / `AddItemViewModel` così da aprire subito `NewProductForm` precompilato senza fermarsi allo step 1 di ricerca.
- `ShoppingListRepository.getByProductId(productId)` (`RoomShoppingListRepository.kt`) ritorna già l'eventuale voce attiva non spuntata (`isChecked = 0`) per quel prodotto.
- `ResolutionOption` (`domain/model/ResolutionOption.kt`) definisce già `SUM`, `REPLACE`, `SEPARATE`, `CANCEL`, ma non esiste ancora un use case di dominio condiviso per applicarli; crearlo (es. `ResolveShoppingItemDuplicateUseCase`) garantisce coerenza e testabilità.
- Il salvataggio di `ShoppingItem` (DB v7) richiede la compilazione di `productName`, la verifica di eventuali regole apprese tramite `AssignCanonicalCategoryUseCase` (`level3Id`) e la registrazione di nuove marche/varianti tramite `UserAttributeRepository.remember(...)`.

## DI, UI, accessibilità e test esistenti

- Koin (`di/DomainModule.kt`, `di/PresentationModule.kt`, `di/RepositoryModule.kt`) ha un test di integrità (`KoinModuleTest.kt`) che verifica tutte le risoluzioni: ogni nuovo gateway/use case/ViewModel va registrato nei moduli Koin.
- `DarkModeTokenUsageTest.kt` verifica che i componenti UI usino esclusivamente token `TogoTheme` senza colori hardcoded.
- I dialog/sheet usano `dialogAccessibilityModifier(...)` (`presentation/components/DialogAccessibility.kt`) e `DialogProperties(usePlatformDefaultWidth = false)` dove sono presenti `OutlinedTextField` per evitare loop di misura su Robolectric.
- `EndToEndRegressionTest.kt` (`test04_voiceFlow_endToEnd_directAdd_and_ambiguousPrefill`) e i test in `app/src/test/java/it/togo/app/presentation/voice/` testano oggi il vecchio flusso a due sheet (`VoiceBottomSheet` + `VoiceConfirmationSheet`) e andranno aggiornati di pari passo con l'introduzione del nuovo flusso conversazionale.
