---
name: 'Togo'
type: architecture-spine
purpose: build-substrate
altitude: feature
paradigm: 'Clean Architecture with Unidirectional Data Flow (MVI/UDF)'
scope: 'TOGO Android Native App MVP'
status: final
created: '2026-10-07'
updated: '2026-12-16'
binds:
  - FR-1
  - FR-2
  - FR-3
  - FR-4
  - FR-5
  - FR-6
  - FR-7
  - FR-8
  - FR-9
  - FR-10
  - FR-11
  - FR-12
  - FR-13
  - FR-14
sources:
  - _bmad-output/planning-artifacts/prds/prd-Togo-2026-09-20/prd.md
  - _bmad-output/planning-artifacts/briefs/brief-Togo-2026-09-20/brief.md
  - _bmad-output/planning-artifacts/ux-designs/ux-Togo-2026-10-07/DESIGN.md
  - _bmad-output/planning-artifacts/ux-designs/ux-Togo-2026-10-07/EXPERIENCE.md
  - _bmad-output/specs/spec-assistente-vocale/SPEC.md
companions: []
---

# Architecture Spine — Togo

## Design Paradigm

TOGO adotta una **Clean Architecture con Unidirectional Data Flow (UDF / MVI)** implementata in Kotlin nativo su Android. Il codice è strutturato in tre layer concentrici con direzione delle dipendenze rigorosamente verso l'interno:

1. **Presentation Layer (`presentation.*`, `ui.*`):** Composable Jetpack Compose e Android `ViewModel`. Gestisce il rendering dell'interfaccia ad alto contrasto secondo `DESIGN.md`, riceve intenti utente ed emette stati immutabili (`StateFlow<UiState>`).
2. **Domain Layer (`domain.*`):** Nucleo logico in **puro Kotlin** (nessuna dipendenza da framework Android). Contiene Use Case, entità di dominio, motore dialogico vocale (`VoiceDialogEngine`), parser vocale/testuale, normalizzazione unità e logica di rilevamento duplicati.
3. **Data Layer (`data.*`):** Implementazione dei repository, database Room SQLite (local-first SSOT), gateway vocali Android (`InAppSpeechRecognizerGateway`, `AndroidTextToSpeechGateway`, fallback `AndroidVoiceRecognitionGateway`) e gestione del seed del catalogo.

```mermaid
flowchart TD
    subgraph Presentation ["Presentation Layer (Jetpack Compose + ViewModel)"]
        UI["Compose UI (High-Contrast Utility)"]
        VM["ViewModels (StateFlow / UDF)"]
        UI -->|UiEvent| VM
        VM -->|UiState| UI
    end

    subgraph Domain ["Domain Layer (Pure Kotlin - Zero Android Imports)"]
        UC["Use Cases, VoiceDialogEngine & Parsers"]
        DM["Domain Models & Rules (Catalog, Units, Duplicates)"]
        UC --> DM
    end

    subgraph Data ["Data Layer (Local-First SSOT)"]
        REPO["Repository Implementations"]
        ROOM["Room Database (SQLite)"]
        ASSET["Pre-packaged Catalog Asset (1400+ items)"]
        VOICE["Android Speech & TTS Gateways"]
        REPO --> ROOM
        REPO --> ASSET
        REPO --> VOICE
    end

    VM -->|Invokes| UC
    REPO -.->|Implements Interfaces of| UC
```

## Invariants & Rules

```mermaid
flowchart LR
    Presentation["presentation"] -->|depends on| Domain["domain"]
    Data["data"] -->|depends on| Domain["domain"]
    Domain -->|no dependency| External["(Pure Kotlin)"]
    Presentation -.->|NO direct access| Data
```

### AD-1 — Pure Kotlin Domain Layer [ADOPTED]

- **Binds:** `domain.model`, `domain.parser`, `domain.normalizer`, `domain.usecase`, all business logic.
- **Prevents:** Accoppiamento delle regole di business (parsing della lingua italiana, normalizzazione unità, deduplicazione) al framework Android (`Context`, `AndroidViewModel`, `RecognizerIntent`), garantendo testabilità unitaria istantanea e isolamento architetturale.
- **Rule:** Il package `domain` non deve contenere alcun import da `android.*`. Tutte le dipendenze esterne devono essere modellate tramite interfacce (Gateway / Repository pattern). I test del dominio devono essere eseguiti come test JVM puri senza emulatore o Robolectric.

### AD-2 — Single-Writer Local Persistence via Room & Kotlin Flow [ADOPTED]

- **Binds:** `data.database`, `domain.repository`, `data.repository`, gestione lista attiva, storico, tassonomia e azioni della lista Da fare.
- **Prevents:** Incoerenze e race condition tra schermate (es. modifica vocale contemporanea a spunta in corsia), desincronizzazioni di stato, letture parziali durante le transazioni di checkout e scritture parziali nell'import di azioni.
- **Rule:** Il database SQLite locale gestito tramite Room è l'unica sorgente di verità (Single Source of Truth) dell'app. Qualsiasi lettura di stato verso la UI avviene tramite flussi immutabili `Flow<T>`. Tutte le mutazioni (aggiunta, spunta, conclusione spesa, eliminazione, aggiunta/modifica/eliminazione azioni) devono essere atomiche, eseguite su thread IO e coordinate esclusivamente tramite `ShoppingListRepository`. L'operazione "Concludi spesa" (`CheckoutShoppingListUseCase`) esegue una transazione atomica Room che trasferisce tutte le voci con `is_checked = 1` nella tabella `HISTORICAL_ITEM` (upsert incrementando `purchase_count`), le rimuove da `SHOPPING_ITEM`, e preserva intatte le voci non spuntate. L'operazione "Concludi attività" elimina le sole azioni spuntate della tabella `ACTION_ITEM` senza scrivere `HISTORICAL_ITEM` e senza incrementare conteggi. Le azioni sono modellate in una tabella dedicata `ACTION_ITEM` (testo, ambito, urgenza, stato spunta, timestamp) indipendente da `SHOPPING_ITEM` e dal catalogo prodotti; la migrazione Room 5→6 crea tale tabella in modo non distruttivo preservando il catalogo precompilato. L'import del blocco `[DA FARE]` è tutto-o-niente: validato prima e applicato in un'unica transazione Room, senza scritture parziali.

### AD-3 — Bundled Pre-populated Catalog Seed with User Overlay [ADOPTED]

- **Binds:** Catalogo prodotti (FR-11, FR-12), tassonomia Livello 1-3, sinonimi.
- **Prevents:** Dipendenza da connessioni di rete per il cold start, attese al primo avvio per importazioni pesanti o corruzione del catalogo curato di riferimento (1.000 alimentari + 400 non alimentari) da parte di modifiche dell'utente.
- **Rule:** Il catalogo curato iniziale è fornito come database SQLite precompilato (`catalog.db`) distribuito negli asset dell'APK e inizializzato al primo avvio tramite `createFromAsset()`. Le nuove Famiglie prodotto o Livelli 3 creati dall'utente risiedono nella stessa struttura con flag esplicito `is_user_defined = 1` o in tabelle dedicate di overlay, in modo che eventuali aggiornamenti del catalogo base non sovrascrivano mai le personalizzazioni locali.

### AD-4 — Decoupled Conversational Speech & TTS Gateways [ADOPTED]

- **Binds:** `presentation.voice`, `domain.voice`, `data.voice`, FR-3, FR-4.
- **Prevents:** Blocco dell'applicazione o indisponibilità delle funzioni core in assenza di connettività, eco tra TTS e microfono, e accoppiamento rigido con SDK AI o vocali proprietari di terze parti.
- **Rule:** Il dialogo vocale è orchestrato dalla macchina a stati pura `VoiceDialogEngine` tramite le astrazioni `ConversationalVoiceGateway`, `TextToSpeechGateway` e `VoiceRecognitionGateway`. In produzione `InAppSpeechRecognizerGateway` (`android.speech.SpeechRecognizer`, `it-IT`) e `AndroidTextToSpeechGateway` operano con gestione `AudioFocus`, mutua esclusione anti-eco TTS/STT e toggle muto; se il servizio in-app non è disponibile, l'app effettua fallback automatico su `AndroidVoiceRecognitionGateway` (`RecognizerIntent.ACTION_RECOGNIZE_SPEECH`, `it-IT`). In caso di errore, silenzio prolungato o prodotto assente dal catalogo, `VoiceErrorRecovery` e `VoiceAssistantViewModel` offrono il passaggio immediato al form manuale precompilato (`NewProductForm` / `AddItemBottomSheet`) senza perdere il contesto.

### AD-5 — Deterministic Input Pipeline (Tokenize -> Match -> Deduplicate -> Confirm) [ADOPTED]

- **Binds:** `domain.parser.VoiceCommandParser`, `domain.usecase.ResolveVoiceProductUseCase`, `domain.usecase.ResolveShoppingItemDuplicateUseCase`, `domain.usecase.AssignCanonicalCategoryUseCase`, inserimento vocale e manuale (FR-1, FR-3, FR-5, FR-6, FR-7).
- **Prevents:** Mutazioni silenziose della lista, aggregazioni arbitrarie di unità incompatibili (es. sommare pezzi a litri), o salvataggi di voci non classificate nel catalogo.
- **Rule:** Qualsiasi input (testo trascritto dal vocale o digitato dall'utente) attraversa obbligatoriamente la pipeline deterministica:
  1. *Tokenize & Extract:* `VoiceCommandParser` estrae quantità numerica (incluse parole e numeri composti italiani), unità di misura (inclusi contenitori es. `BARATTOLO`/`VASETTO`), nome prodotto ed eventuali attributi (`brand`, `variant`, `condition`);
  2. *Catalog Match & Learned Rules:* `ResolveVoiceProductUseCase` e `AssignCanonicalCategoryUseCase` individuano il Prodotto canonico e la Categoria canonica (Livello 1 -> Livello 2 -> Livello 3), applicando regole apprese indicizzate su `(user_expression, product_id)`;
  3. *Duplicate Check:* `ResolveShoppingItemDuplicateUseCase` e il check manuale verificano se in `SHOPPING_ITEM` esiste già una voce non spuntata corrispondente nella stessa categoria/chiave prodotto (e attributi rilevanti in import);
  4. *User Confirmation Gate:* nessuna voce viene salvata automaticamente in modo opaco. Nel flusso vocale `VoiceDialogEngine` chiede esplicita conferma finale (*"Confermi di aggiungere …?"*) e per i duplicati presenta le tre scelte:
     - *Somma quantità:* consentita solo se le unità sono compatibili (es. kg e g, l e ml); aggiorna la riga esistente convertendo e sommando le quantità e aggiornando `updated_at`;
     - *Sostituisci:* sovrascrive quantità, unità e attributi della riga esistente previa conferma;
     - *Crea voce separata:* inserisce un nuovo record indipendente in `SHOPPING_ITEM` con nuovo UUID.
     Se il prodotto non è presente nel catalogo, viene aperta la scheda manuale guidata (`NewProductForm`).

### AD-6 — Unidirectional Data Flow (UDF) & Screen State in Presentation [ADOPTED]

- **Binds:** Schermate e fogli Compose (`ActiveListScreen`, `VoiceAssistantSheet`, `AddItemBottomSheet`, `ActionSheet`, `HistoryScreen`, `LearnedRulesScreen`, `UserCategoriesScreen`, `UserProductsScreen`, `UserAttributesScreen`, `ImportListScreen`, `SettingsScreen`, `AboutScreen`).
- **Prevents:** Molteplicità di stati mutabili sparsi tra Composable, cicli infiniti di ricomposizione e incoerenze visive durante animazioni di check-off.
- **Rule:** Ogni schermata o foglio modale è governato da una singola classe di stato immutabile `UiState` esposta tramite `StateFlow` dal rispettivo `ViewModel`. La UI reagisce esclusivamente allo stato emesso ed invia interazioni tramite eventi tipizzati (`UiEvent` / callback ViewModel). Nessun Composable memorizza stato di dominio in `rememberSaveable` se non per dettagli cosmetici o transitori di UI (es. selezioni locali di dialoghi o bozze testuali non inviate).

### AD-7 — Sandbox Plain-Text Sharing via Android Intent [ADOPTED]

- **Binds:** FR-10, `feature.share`, condivisione spesa e/o cose da fare.
- **Prevents:** Dipendenze da server di condivisione esterni, registrazioni account, fughe involontarie dello storico acquisti e delle regole apprese dell'utente, e blocco della condivisione quando una delle due liste è vuota.
- **Rule:** La condivisione esporta esclusivamente voci correntemente attive (non spuntate), formattate come testo leggibile strutturato, tramite Android `Intent.ACTION_SEND` (`text/plain`). L'utente sceglie tra tre opzioni: `Solo spesa` (formato attuale `[L1] / + L2 / - L3`), `Solo azioni` (solo il blocco `[DA FARE]` con `+ AMBITO`, `- URGENZA` e riga azione indentata di due spazi), o `Entrambe` (prima la spesa, poi `[DA FARE]`). Le azioni spuntate sono sempre escluse. L'oggetto è `Lista spesa TOGO`, `Cose da fare TOGO` o `Lista spesa e cose da fare TOGO` in base alla scelta. Se una parte è vuota, il relativo blocco viene omesso; se entrambe sono vuote, la condivisione è disabilitata con messaggio. Nessun dato dello storico o metadato privato dell'utente viene mai incluso nell'export. `ShareListUseCase` restituisce il testo da condividere anche quando la spesa è vuota ma ci sono azioni da condividere (non restituisce `null` solo perché la spesa è vuota).

### AD-8 — Pager Orizzontale e Navigazione tra Spesa e Da fare [ADOPTED]

- **Binds:** `presentation.activelist`, `AppNavigator`, `HorizontalPager`, `domain.repository`, CAP-1, CAP-5, CAP-6.
- **Prevents:** Il pager che intercetta lo swipe iniziato su una riga (rompere il gesto del cestino), navigazione ambigua tra le due liste, back da Da fare che esce dall'app invece di tornare a Spesa.
- **Rule:** L'intestazione fissa sopra la lista contiene titolo della pagina (`Spesa (N)` / `Da fare (N)`), frecce di cambio pagina e azioni globali (Storico solo su Spesa, Condividi e Impostazioni su entrambe). Il cambio pagina tramite swipe avviene solo se il drag inizia sull'intestazione, su un'intestazione di gruppo o su uno spazio non occupato da righe; lo swipe orizzontale su una riga resta esclusivamente il gesto del cestino e non muove il pager. Le frecce di pagina sono sempre focusabili e utilizzabili con TalkBack; la freccia senza pagina disponibile è disabilitata ma annunciata. Il back dalla pagina Da fare torna a Spesa (non esce dall'app), gestito tramite `PredictiveBackHandler` coordinato con il pager. L'app parte sempre dalla pagina Spesa a freddo; pagina corrente e posizione di scorrimento sopravvivono a rotazione e navigazione interna. Le azioni della lista Da fare non occupano nodi L1/L2/L3, non diventano prodotti canonici e non compaiono nella ricerca prodotti.

## Consistency Conventions

| Concern | Convention |
| --- | --- |
| Naming (Entità e Modelli) | PascalCase: `ShoppingItem`, `CanonicalProduct`, `TaxonomyLevel`, `LearnedRule`, `HistoricalItem`, `ActionItem`, `UserAttribute`. |
| Naming (Use Cases) | Verbo + Nome + `UseCase`: `ResolveVoiceProductUseCase`, `ResolveShoppingItemDuplicateUseCase`, `AssignCanonicalCategoryUseCase`, `ShareListUseCase`, `ImportShoppingListUseCase`. |
| Naming (Repository) | Nome + `Repository` (interfaccia in `domain`), `Room` + Nome + `Repository` (in `data`). |
| Naming (UI & Compose) | Schermate terminano in `Screen` (es. `ActiveListScreen`, `UserCategoriesScreen`), fogli in `Sheet`/`BottomSheet` (es. `VoiceAssistantSheet`, `AddItemBottomSheet`, `ActionSheet`), dialog in `Dialog` (es. `DuplicateResolutionDialog`). |
| Formato Identificativi | `UUID` v4 in formato stringa esadecimale per ID delle voci spesa e storico; interi a 64 bit (`Long`) per ID del catalogo tassonomico preinstallato. |
| Formato Date e Timestamp | Unix epoch milliseconds (`Long`) per persistenza interna SQLite; formattazione locale `it-IT` in presentazione. |
| Rappresentazione Quantità | Valore scalare (`Double` o `BigDecimal`) associato a enum tipizzato `StandardUnit` (`Gram`, `Kilogram`, `Milliliter`, `Liter`, `Piece`, `Package`, ecc.). |
| Gestione Errori | Sealed class / interface di dominio `AppResult<T>` (`Success`, `Failure(ErrorType)`) o eccezioni tipizzate gestite nei repository. Zero crash non catturati. |
| Iniezione Dipendenze | Koin 4.x con moduli espliciti (`domainModule`, `dataModule`, `presentationModule`). Nessuna iniezione manuale tramite singleton globali. |
| Concorrenza e Threading | Coroutines con Dispatcher espliciti: `Dispatchers.IO` per DB e storage, `Dispatchers.Default` per parsing/NLP regex, `Dispatchers.Main` per UI. |

## Stack

| Name | Version |
| --- | --- |
| Kotlin | 2.4.20 |
| Android Gradle Plugin (AGP) | 8.12.3 (min. richiesto da KSP 2.3.x — `addKspConfigurations`) |
| Gradle | 8.13 |
| KSP (Room codegen) | 2.3.12 (standalone; richiede AGP ≥ 8.12) |
| Android SDK (Compile & Target) | 35 |
| Android SDK (Min API) | 24 |
| Jetpack Compose BOM | 2026.09.00 |
| Jetpack Compose Material 3 | via BOM |
| Room Database (KSP) | 3.0.1 |
| Koin Android & Compose | 4.2.2 |
| Kotlinx Coroutines | 1.9.0 |
| Kotlinx Serialization | 1.7.3 |

## Structural Seed

### System Context Diagram

```mermaid
flowchart TD
    User["Utente Mike (In negozio o a casa)"]
    AndroidOS["Android OS (SpeechRecognizer / TTS / Share Sheet)"]
    TogoApp["TOGO App (Android Native Container)"]
    RoomDB[("SQLite Database (Room Local Store)")]
    AssetCatalog[("Pre-packaged Catalog Asset (1400+ Prodotti)")]

    User -->|Voce / Tocco| TogoApp
    TogoApp -->|SpeechRecognizer & TTS it-IT (+ fallback RecognizerIntent)| AndroidOS
    AndroidOS -->|Trascrizione testo| TogoApp
    TogoApp -->|ACTION_SEND text/plain| AndroidOS
    TogoApp -->|Read / Write| RoomDB
    TogoApp -->|Seed Read| AssetCatalog
```

### Core Entity Relationship Diagram (ERD)

```mermaid
erDiagram
    TAXONOMY_LEVEL_1 ||--o{ TAXONOMY_LEVEL_2 : contains
    TAXONOMY_LEVEL_2 ||--o{ TAXONOMY_LEVEL_3 : contains
    TAXONOMY_LEVEL_3 ||--o{ CANONICAL_PRODUCT : categorizes
    CANONICAL_PRODUCT ||--o{ SYNONYM : has
    CANONICAL_PRODUCT ||--o{ SHOPPING_ITEM : references
    CANONICAL_PRODUCT ||--o{ HISTORICAL_ITEM : references
    CANONICAL_PRODUCT ||--o{ LEARNED_RULE : triggers

    TAXONOMY_LEVEL_1 {
        bigint id PK
        string name "Alimentare | Non alimentare"
        int sort_order
    }

    TAXONOMY_LEVEL_2 {
        bigint id PK
        bigint level1_id FK
        string name "Ortofrutta, Banco frigo..."
        int sort_order
    }

    TAXONOMY_LEVEL_3 {
        bigint id PK
        bigint level2_id FK
        string name "Latte, Yogurt, Pasta..."
        boolean is_user_defined
    }

    CANONICAL_PRODUCT {
        bigint id PK
        bigint level3_id FK
        string name "Latte parzialmente scremato"
        boolean is_user_defined
    }

    SYNONYM {
        bigint id PK
        bigint product_id FK
        string term "latte scremato, latte ps"
    }

    SHOPPING_ITEM {
        string id PK "UUID"
        bigint product_id FK
        double quantity
        string unit "L, KG, PEZZI..."
        string brand "opzionale"
        string variant "opzionale"
        string condition "opzionale"
        boolean is_checked "false = attivo, true = preso"
        bigint created_at
        bigint updated_at
    }

    HISTORICAL_ITEM {
        string id PK "UUID"
        bigint product_id FK
        double last_quantity
        string last_unit
        bigint purchased_at
        int purchase_count
    }

    LEARNED_RULE {
        string id PK "UUID"
        string user_expression "unique with product_id"
        bigint product_id FK "unique with user_expression"
        bigint level3_id FK
        bigint last_applied_at
        boolean is_active
    }

    ACTION_ITEM {
        string id PK "UUID"
        string text
        string scope "HOUSE | ERRANDS | HEALTH | WORK | OTHER"
        string urgency "URGENT | WHENEVER | EXCEPTIONAL"
        boolean is_checked
        bigint created_at
        bigint updated_at
    }

    USER_ATTRIBUTE {
        string id PK "UUID"
        string kind "BRAND | VARIANT | CONDITION"
        string value
    }
```

### Source Tree Scaffold

```text
app/src/main/java/it/togo/app/
  TogoApplication.kt                 # Inizializzazione Koin e lifecycle globale
  MainActivity.kt                    # Activity host single-activity Compose
  AppNavigator.kt                    # Navigazione schermate + PredictiveBackHandler pager
  core/
    TogoLog.kt                       # Logging debug gated su BuildConfig.DEBUG
  di/                                # Moduli di Dependency Injection (Koin)
    DatabaseModule.kt
    DomainModule.kt
    PresentationModule.kt
    RepositoryModule.kt
  domain/                            # Layer puro Kotlin (Zero dipendenze Android)
    action/                          # Validazione, normalizzazione e export Cose da fare
    catalog/                         # Normalizzazione nomi e ordinamento alfabetico L1/L2/L3
    category/                        # Assegnazione e correzione categoria canonica
    importlist/                      # Parser blocco Spesa + [DA FARE]
      ShoppingListImportParser.kt
    model/                           # Entità di dominio immutabili
      ActionItem.kt / ActionScope.kt / ActionUrgency.kt / ActionGroup.kt
      ShoppingItem.kt / CanonicalProduct.kt / TaxonomyLevel.kt / StandardUnit.kt
      LearnedRule.kt / HistoricalItem.kt / UserAttribute.kt / ProductAttribute.kt
    parser/
      ParsedCommand.kt / VoiceCommandParser.kt
    product/
      ProductUnitResolver.kt
    resolver/
      ProductResolver.kt
    usecase/                         # Business capabilities
      ResolveVoiceProductUseCase.kt / ResolveShoppingItemDuplicateUseCase.kt
      AssignCanonicalCategoryUseCase.kt / CorrectCategoryUseCase.kt
      CreateCanonicalProductUseCase.kt / CreateUserLevel3UseCase.kt
      AddActionUseCase.kt / UpdateActionUseCase.kt / DeleteActionUseCase.kt
      CheckOffActionUseCase.kt / GetActionsUseCase.kt / CheckDuplicateActionUseCase.kt
      ShareListUseCase.kt / ImportShoppingListUseCase.kt / LearnedRuleManager.kt
    voice/                           # Motore conversazionale, TTS/STT interfaces, recovery
      ConversationalVoiceGateway.kt / TextToSpeechGateway.kt
      VoiceRecognitionGateway.kt / VoiceDialogEngine.kt / VoiceDialogModels.kt
      VoiceTurnParser.kt / VoicePromptBuilder.kt / VoiceErrorRecovery.kt
    repository/                      # Interfacce repository
      ShoppingListRepository.kt / CatalogRepository.kt
      HistoryRepository.kt / LearnedRulesRepository.kt / UserAttributeRepository.kt
  data/                              # Layer di persistenza e gateway esterni
    database/                        # Room Database, Migrations & DAOs
      TogoDatabase.kt / CatalogQueries.kt
      *Migration.kt
      dao/ (ActionItemDao, CatalogDao, HistoryDao, LearnedRulesDao, ShoppingItemDao, UserAttributeDao)
      entity/ (ActionItemEntity, CatalogEntities, HistoricalItemEntity, LearnedRuleEntity, ShoppingItemEntity, SynonymEntity, UserAttributeEntity, TypeConverters)
    repository/                      # Implementazioni Room
      RoomShoppingListRepository.kt / RoomCatalogRepository.kt
      RoomHistoryRepository.kt / RoomLearnedRulesRepository.kt / RoomUserAttributeRepository.kt
    voice/                           # Gateway vocale Android (SpeechRecognizer, TTS, fallback RecognizerIntent)
      InAppSpeechRecognizerGateway.kt
      AndroidTextToSpeechGateway.kt
      AndroidVoiceRecognitionGateway.kt
  presentation/                      # Presentation Layer (Jetpack Compose + ViewModel)
    activelist/                      # Pager Spesa / Da fare
      ActiveListScreen.kt / ActiveListViewModel.kt / ActiveListUiState.kt
      ItemRow.kt / ActionRow.kt / ActionSheet.kt / CategoryHeader.kt
      PresiSection.kt / FatteSection.kt / ConcludeActionsDialog.kt / ShareSelectionDialog.kt / EmptyState.kt / VoiceFab.kt
    voice/                           # Foglio conversazionale assistente vocale
      VoiceAssistantSheet.kt / VoiceAssistantViewModel.kt / VoiceAssistantUiState.kt
    additem/                         # Sheet aggiunta/modifica, ricerca, nuovo prodotto e duplicati
      AddItemBottomSheet.kt / AddItemViewModel.kt / AddItemUiState.kt
      NewProductForm.kt / ProductSearchField.kt / QuantityUnitPicker.kt / AttributeSection.kt
      DuplicateResolutionDialog.kt / CategoryCorrectionDialog.kt
      DuplicateLevel3WarningDialog.kt / DuplicateProductWarningDialog.kt
    history/
      HistoryScreen.kt / HistoryViewModel.kt / HistoryUiState.kt
    rules/
      LearnedRulesScreen.kt / LearnedRulesViewModel.kt / LearnedRulesUiState.kt
    search/
      SearchResultItem.kt
    settings/                        # Impostazioni e gestione dati utente
      SettingsScreen.kt / UserDataViewModel.kt
      UserCategoriesScreen.kt / UserProductsScreen.kt / UserAttributesScreen.kt
      ImportListScreen.kt / ImportListViewModel.kt / AboutScreen.kt
    components/
      DialogAccessibility.kt / UserDefinedBadge.kt
  ui/theme/                          # Design System (DESIGN.md tokens)
    Color.kt / ComponentTokens.kt / FocusRing.kt / Shape.kt / Spacing.kt / TogoTheme.kt / Typography.kt
```

## Capability → Architecture Map

| Capability / Requirement | Lives in | Governed by |
| --- | --- | --- |
| FR-1: Creazione voce manuale | `presentation.additem`, `domain.repository.ShoppingListRepository` | AD-1, AD-5, AD-6 |
| FR-2: Visualizzazione e ordinamento lista | `presentation.activelist`, `domain.catalog.TaxonomyAlphabeticalOrder` | AD-2, AD-6, AD-8 |
| FR-3: Assistente vocale conversazionale | `presentation.voice`, `domain.voice.VoiceDialogEngine`, `data.voice` | AD-1, AD-4, AD-5 |
| FR-4: Conferma e annullamento vocale | `presentation.voice.VoiceAssistantSheet`, `domain.voice` | AD-4, AD-5, AD-6 |
| FR-5: Assegnazione categoria e apprendimento | `domain.usecase.AssignCanonicalCategoryUseCase`, `data.repository.RoomLearnedRulesRepository` | AD-1, AD-2, AD-5 |
| FR-6: Normalizzazione prodotto e quantità | `domain.parser.VoiceCommandParser`, `domain.product.ProductUnitResolver`, `domain.model.StandardUnit` | AD-1, AD-5 |
| FR-7: Rilevamento duplicati e risoluzione | `domain.usecase.ResolveShoppingItemDuplicateUseCase`, `presentation.additem`, `presentation.voice` | AD-1, AD-5, AD-6 |
| FR-8: Depennamento voce (check-off) | `presentation.activelist`, `domain.repository.ShoppingListRepository` | AD-2, AD-6 |
| FR-9: Riaggiunta da storico | `presentation.history`, `domain.repository.ShoppingListRepository` | AD-1, AD-2, AD-5 |
| FR-10: Condivisione lista attiva e import testuale | `domain.usecase.ShareListUseCase`, `domain.usecase.ImportShoppingListUseCase`, `presentation.settings.ImportListScreen` | AD-2, AD-7 |
| FR-11: Catalogo iniziale e ricerca (1400+ prodotti) | `data.database`, `domain.repository.CatalogRepository`, `presentation.additem.ProductSearchField` | AD-1, AD-2, AD-3 |
| FR-12: Estensione e gestione categorie/prodotti/attributi utente | `presentation.additem.NewProductForm`, `presentation.settings.UserCategoriesScreen`, `UserProductsScreen`, `UserAttributesScreen` | AD-1, AD-2, AD-3 |
| FR-13: Attributi prodotto (marca, variante, conservazione) | `domain.model.ShoppingItem`, `domain.model.ProductAttribute`, `presentation.additem.AttributeSection` | AD-1, AD-5 |
| FR-14: Contributi catalogo centrale (evoluzione futura) | Deferred / evoluzioni successive | Deferred (nessuna dipendenza cloud MVP) |

## Deferred

Le seguenti decisioni sono esplicitamente rinviate a rilasci successivi per preservare l'integrità del perimetro MVP local-first:

1. **Sincronizzazione Cloud Multi-Device & Collaborazione:**
   - *Motivazione:* L'MVP è al 100% local-first su un singolo dispositivo (Mike). L'introduzione di CRDT, backend remoto o autenticazione complicherebbe lo stack senza validare il valore primario dell'app.
2. **Server Centrale per Nuovi Prodotti & Moderazione AI (FR-14):**
   - *Motivazione:* Le aggiunte degli utenti rimangono strettamente locali in SQLite. La pipeline di invio proposte, deduplicazione remota e governance del catalogo centrale richiede un'infrastruttura backend dedicata non necessaria al lancio.
3. **Scansione Barcode / OCR Scontrini:**
   - *Motivazione:* Il percorso prioritario di cattura è il binomio voce + ricerca testuale rapida nel catalogo curato. La gestione di scanner ottico e database SKU commerciali è differita a una fase successiva.
4. **Supporto Multi-Lista e Percorsi Ottimizzati nel Supermercato:**
   - *Motivazione:* L'esperienza è concentrata sull'unica lista attiva "Spesa" ordinata per corsie standard della grande distribuzione italiana. L'ordinamento personalizzato per negozio o store layout è posticipato.
