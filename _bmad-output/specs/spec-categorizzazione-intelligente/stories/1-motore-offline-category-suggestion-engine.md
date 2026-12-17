---
title: 'Story 1: Motore offline CategorySuggestionEngine, lessico semantico ed esempi L3'
type: 'feature'
created: '2026-12-17'
status: 'done'
route: 'dispatch'
review_loop_iteration: 0
baseline_revision: '2497c5b0bdf7c207b4c787122d3a74fb487e5032'
baseline_commit: '2497c5b0bdf7c207b4c787122d3a74fb487e5032'
context:
  - '{project-root}/_bmad-output/specs/spec-categorizzazione-intelligente/SPEC.md'
  - '{project-root}/_bmad-output/specs/spec-categorizzazione-intelligente/classification-rules.md'
  - '{project-root}/_bmad-output/specs/spec-categorizzazione-intelligente/brownfield.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** Quando l'utente inserisce un prodotto nuovo (es. `"fagiolini"`), Togo non offre alcuna pre-classificazione locale e non espone prodotti di esempio per orientarsi tra i 455 Livelli 3; un match naive sulla sottostringa produrrebbe inoltre falsi amici (es. `fagioli` → `Legumi secchi`).

**Approach:** Introdurre nel layer `domain/` il motore offline `CategorySuggestionEngine` (con `SemanticCategoryLexicon`, modificatori di contesto, scoring su prodotti/sinonimi/tassonomia/regole, soglie `HIGH`/`MEDIUM`/`LOW` ed esempi L3) più i metodi di lettura indice su `CatalogRepository`/`CatalogDao` e la registrazione in Koin.

## Boundaries & Constraints

**Always:**
- Restare 100% offline e senza import `android.*` / `androidx.*` in `domain/` (`DomainArchitectureTest`).
- Risolvere ogni L3 del lessico semantico e dei parcheggi (`"Alimentari da classificare"`, `"Non alimentari da classificare"`) per nome normalizzato sulla tassonomia caricata, mai per ID numerico hardcoded.
- Dare ai nuovi metodi su `CatalogRepository` implementazioni di default safe (`emptyList()`/`emptyMap()`) per non rompere i ~25 fake nei test esistenti.
- Esporre API di dominio riusabili dalle storie successive (`suggest`, `suggestFromProduct`, `resolveUnclassifiedSuggestion`, `searchSimilarProducts`, `examplesForLevel3`).

**Never:**
- Modificare lo schema Room, `catalog.db` o i permessi di `AndroidManifest.xml`.
- Chiamare `CatalogRepository.getByLevel3(...)` nei percorsi di default senza guardia, perché nei fake lancia `UnsupportedOperationException`.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|---|---|---|---|
| Prodotto fresco non in catalogo (falso amico) | `"fagiolini"` su tassonomia reale | Top-1 `Ortofrutta › Ortaggi freschi › Legumi freschi`, `HIGH`, esempi `["Fave fresche", "Piselli freschi"]` | Se L3 non esiste nella tassonomia parziale dei test, degrada su altro segnale |
| Modificatore surgelato | `"fagiolini surgelati"` o `"fagiolini"` + hint `"surgelati"` | Top-1 `Surgelati › Frutta e verdura surgelate › Verdure e legumi`, `HIGH` | N/A |
| Modificatore conserva / secco | `"fagiolini in scatola"` / `"fagiolini secchi"` | Sposta Top-1 su `Legumi in scatola e in vaso` / `Legumi secchi` (`>= MEDIUM`) | N/A |
| Composti e match catalogo | `"pesto di pistacchio"`, `"burrata di bufala"` | `Sughi, pesti e salse da cucina` (`HIGH`), `Mozzarella, burrata e fiordilatte` o `Ricotta e altri formaggi freschi` (`HIGH`) | Verifica risoluzione dinamica sui nomi reali di `catalog.db` |
| Disambiguazione non-food | `"detersivo piatti al limone"` | `Pulizia e consumabili casa › Piatti e lavastoviglie › ...` (`HIGH`), NON `Ortofrutta › Agrumi` | Modificatore non-food penalizza rami alimentari |
| Stringa ignota / vuota | `"xzqwert123"` / `""` | `suggestions` vuota o `topConfidence == LOW` | Nessuna eccezione; risultato valido |
| Ereditarietà e parcheggio | `suggestFromProduct(p)` / `resolveUnclassifiedSuggestion(isFood)` | Ritorna `CategorySuggestion` completa di L1/L2/L3 ed esempi; `isFood=true/false` mappa su `Alimentari/Non alimentari da classificare` | Se prodotto o tassonomia mancanti, ritorna `null` o fallback sicuro |

</frozen-after-approval>

## Code Map

- `app/src/main/java/it/togo/app/domain/model/CategorySuggestion.kt` -- nuovi tipi puri `SuggestionConfidence`, `SuggestionReason`, `CategorySuggestion`, `CategorySuggestionResult`.
- `app/src/main/java/it/togo/app/domain/repository/CatalogRepository.kt` -- aggiungere `getAllProducts()` e `getSynonymsByProductId()` con default `emptyList()`/`emptyMap()`.
- `app/src/main/java/it/togo/app/data/database/dao/CatalogDao.kt` -- query `getAllWithTaxonomy()` e `getAllSynonyms()` per caricare indice catalogo in una sola lettura.
- `app/src/main/java/it/togo/app/data/repository/RoomCatalogRepository.kt` -- implementare i due nuovi metodi di lettura su `Dispatchers.IO`.
- `app/src/main/java/it/togo/app/domain/category/SemanticCategoryLexicon.kt` -- lessico curato italiano + regole dei modificatori di contesto per i 455 L3 reali di `catalog.db`.
- `app/src/main/java/it/togo/app/domain/category/CategorySuggestionEngine.kt` -- pipeline scoring (`SEMANTIC_LEXICON`, `CONTEXT_MODIFIER`, `CATALOG_PRODUCT_MATCH`, `USER_HISTORY_OR_RULE`, `TAXONOMY_NAME_MATCH`), soglie `HIGH`/`MEDIUM`/`LOW`, esempi L3, `"Simile a…"` e `"Classifica dopo"`.
- `app/src/main/java/it/togo/app/di/DomainModule.kt` -- registrare `single { CategorySuggestionEngine(get(), getOrNull()) }` e verificare `KoinModuleTest`.

## Tasks & Acceptance

**Execution:**
- [x] `app/src/main/java/it/togo/app/domain/model/CategorySuggestion.kt` -- definire i modelli di dominio del suggerimento categoria -- contratto condiviso tra `domain` e `presentation`.
- [x] `app/src/main/java/it/togo/app/domain/repository/CatalogRepository.kt` + `CatalogDao.kt` + `RoomCatalogRepository.kt` -- aggiungere lettura bulk prodotti/sinonimi con default sicuri -- evita query N+1 e preserva tutti i fake esistenti.
- [x] `app/src/main/java/it/togo/app/domain/category/SemanticCategoryLexicon.kt` -- codificare voci semantiche ad alta frequenza e modificatori di contesto mappati ai nomi reali L1/L2/L3 di `catalog.db` -- risolve i falsi amici (`fagiolini`, `detersivo piatti al limone`, ecc.).
- [x] `app/src/main/java/it/togo/app/domain/category/CategorySuggestionEngine.kt` -- implementare scoring normalizzato, hint vocali/reparto, esempi L3, `suggestFromProduct`, `searchSimilarProducts`, `resolveUnclassifiedSuggestion` -- soddisfa CAP-1 e CAP-2.
- [x] `app/src/main/java/it/togo/app/di/DomainModule.kt` -- registrare `CategorySuggestionEngine` nel modulo domain Koin -- abilita injection nelle storie 2, 3, 4 e 5.
- [x] `app/src/test/java/it/togo/app/domain/category/CategorySuggestionEngineTest.kt` -- test JVM su motore puro + test su `catalog.db` reale (`CatalogAcceptanceSupport` o SQLite/Room) per tutta la matrice I/O e `KoinModuleTest` -- certifica precisione e regressione semantica.

**Acceptance Criteria:**
- Given `catalog.db` reale, when `CategorySuggestionEngine.suggest(...)` viene eseguito su tutti i casi della matrice di `classification-rules.md`, then tutti i Top-1 e le soglie di confidenza corrispondono alle aspettative senza rete né permessi extra.
- Given un fake `CatalogRepository` che non implementa i nuovi metodi bulk, when `CategorySuggestionEngine` è invocato, then non lancia eccezioni e usa lessico + tassonomia + regole.

## Implementation Notes

## Spec Change Log

## Review Triage Log

| ID / Source | Rilievo & Posizione | Verdetto | Evidenza di verifica | Route |
|---|---|---|---|---|
| `VG-1` | Hint `"simile a ..."` e match diretti L3/override non esercitati isolatamente in `CategorySuggestionEngineTest` | `medium` | Pre-verificato da `verification-gap`: 3 su 4 test hint passavano già per modificatori query o match catalogo (`formaggio locale`). | `patch` |
| `VG-2` | Match sinonimi via `getSynonymsByProductId()` e filtro `isDanglingSynonym` non verificati via `suggest` (`CategorySuggestionEngine.kt:507-528, 1052`) | `medium` | Pre-verificato da `verification-gap`: nessuna asserzione `suggest` dipende dai sinonimi di `catalog.db` o dallo scarto di sinonimi troncati. | `patch` |
| `VG-3` | `searchSimilarProducts` hydration L1/L2/L3, ordinamento, `limit` e soglia `< 2` char non verificati (`CategorySuggestionEngine.kt:245-296`) | `medium` | Pre-verificato da `verification-gap`: il test su `"piselli"` usa `SqliteCatalogRepository` che lascia null i campi L1/L2 senza verificarne l'hydration. | `patch` |
| `VG-4` | `scoreTaxonomyNames` (`TAXONOMY_NAME_MATCH`) senza test dedicato (`CategorySuggestionEngine.kt:662-701`) | `low` | Pre-verificato da `verification-gap`: nessuna query senza hint dipende da `TAXONOMY_NAME_MATCH`. Patch diretta (1 test). | `patch` |
| `VG-5` | Regole `FRESH`, `NON_FOOD_HOME`, `BABY` e proiezioni cross-ramo non-legumi non testate (`SemanticCategoryLexicon.kt:291-406, 1004-1059`) | `medium` | Pre-verificato da `verification-gap`: `"robiola fresca"` colpisce il lessico esatto senza esercitare la proiezione `FRESH`. | `patch` |
| `VG-6` | Cap `MAX_SUGGESTIONS`, overlap token `LearnedRule` e wiring DI Koin su `LearnedRulesRepository` non verificati (`CategorySuggestionEngine.kt:140-160, 703-741`, `DomainModule.kt:38`) | `medium` | Pre-verificato da `verification-gap`: mancano test con `>= 4` candidati, `LearnedRule` parziale e verifica che `KoinModule` colleghi `LearnedRulesRepository`. | `patch` |
| `VG-Other-1` | `applyHint` ramo `"simile a ..."` non applica `applyContextModifiers` ai risultati del hint (`CategorySuggestionEngine.kt:123-138, 963-983`) | `high` | Confermato: `"simile ai mirtilli surgelati"` / `"simile alle carote surgelate"` su query ignota lasciano `scores` vuoto in step 5 e poi scrivono `Ortofrutta` senza proiezione `Surgelati`. | `patch` |
| `VG-Other-2` | `isDanglingSynonym` omette `" senza"`, `" a"`, `" ai"`, `" ad"` presenti in `catalog.db` (`SemanticCategoryLexicon.kt:117-120, 187-190`) | `high` | Confermato: `"birra senza"` resta indicizzato su `Birre analcoliche` (`0.82`), facendo classificare `"birra"` in `Birre analcoliche` prima di `Lager e pils`. | `patch` |
| `BH-1` | Modificatori non-food catturano omonimi alimentari (`"penne"`, `"conigli"`, `"moka"`, `"ciabatte"`) (`SemanticCategoryLexicon.kt:297-406`) | `high` | Confermato per `"penne"` -> `Penne e matite`, `"conigli"` penalizzato da `PET` (`-0.55`), `"caffe per moka"` penalizzato da `NON_FOOD_HOME`; per `"ciabatte"` isolato l'L3 `Scarpe e ciabatte` è atteso ma va protetto con parole pane. | `patch` |
| `BH-2` | `"cornetti"` (`0.97` `Legumi freschi`) batte `"cornetti alla nutella"`, `"cornetti al pistacchio"`, `"cornetti integrali bio"` (`SemanticCategoryLexicon.kt:496, 514, 888`) | `high` | Confermato: i modificatori di farcitura non inclusi nelle 6 frasi fisse o i token neutri (`"integrali"`/`"bio"`) lasciano `"cornetti"` a `0.97` su `Legumi freschi`. | `patch` |
| `BH-3` | `inflectionKeys` unidirezionale rompe singolari di voci solo plurali (`"oliva"`, `"biscotto"`, `"tovagliolo"`, ecc.) (`SemanticCategoryLexicon.kt:417-446`) | `high` | Confermato: `"oliva"` non genera `"olive"` e cade su `Olio Extra Vergine di Oliva` invece di `Olive e capperi`. | `patch` |
| `BH-4` | `headResolvedSelfContained` letto prima di `scoreSingleWordLexicon` e `CARRIER_HEAD_NOUNS` troppo ampio (`"olio di noci"`) (`CategorySuggestionEngine.kt:80-106, 437-440`) | `high` | Confermato: su `"pesto di rucola"` `tokensResolvedByLexicon` è vuoto alla riga 85; `"olio"`/`"aceto"`/`"sugo"` come carrier fanno vincere l'ingrediente di coda (`"noci"`). | `patch` |
| `BH-5` | `applyHint` preferisce L2 parziali (es. `"Surgelati › Carne e pesce surgelati"`) a L1 exact/principale (`"carne"`, `"pesce"`) e salta modificatori su `"simile a ..."` (`CategorySuggestionEngine.kt:892-983`) | `high` | Confermato: overlap parziale su `l2Tokens` (1/3 token) oscura il match su `L1` (`Carne e salumi`), penalizzandolo `-0.30`. | `patch` |
| `BH-6` | Gap in `level3TraitsByName`, `FRESH_EXTRA_L3_NAMES`, `hasPersonalCare` (`corpo/viso/capelli/detergente intimo`), `in vetro`, `in lattina`, `frutta secca` e negazioni (`SemanticCategoryLexicon.kt:280-407, 920-1059`) | `medium` | Confermati i gap su `hasPersonalCare`, `in vetro`, `in lattina` (`te`), `frutta secca`, `level3TraitsByName` e `FRESH_EXTRA_L3_NAMES`; negazione `"non surgelati"` è rara nei nomi spesa ed è `low` con extra complessità. | `patch` (tratti/modificatori); negazione `rejected` (`low` complesso) |
| `BH-7` | `scoreMultiWordLexicon` insensibile all'ordine (`"latte al cioccolato"` vs `"cioccolato al latte"`) e scarto token monolittera (`"vitamina c"`) (`CategorySuggestionEngine.kt:354-384`, `SemanticCategoryLexicon.kt:260`) | `medium` | Confermato: il bag-of-tokens assegna `0.93` anche a testa/coda invertite e `"c"`/`"d"` vengono scartati se accompagnati da `"masticabile"`/`"gocce"`. | `patch` |
| `BH-8` | `diminutiveStem` a 4 char produce falsi match (`"cappotto"`/`"bottone"`/`"cartone"`), `usedDiminutiveOnly` troppo severo e `TAXONOMY_NOISE_WORDS` privo di stati (`CategorySuggestionEngine.kt:595-637, 1266-1270`) | `high` | Confermato: stem a 4 caratteri matcha radici estranee e `"xzqwert surgelato"` / `"xzqwert fresco"` colpisce `taxonomyScore` + `CONTEXT_BOOST` fino a `HIGH`. | `patch` |
| `BH-9` | Reload completo ad ogni chiamata e bonus `LearnedRule` (`+0.05`) incapace di superare lessico (`0.90`) (`CategorySuggestionEngine.kt:718-741, 1033-1068`) | `false` / `low` | Il bonus `+0.05` è esplicitamente prescritto da `classification-rules.md:67` (`false` sul bonus); re-parsing rule e reload tassonomia sono `low` non problematici in JVM (`<5ms`, garantiscono invalidazione automatica nei fake reattivi). | `rejected` |
| `BH-10` | Edge case normalizzatore (`sott’oli`, `hasVeganFoodAnchor`, `senza` splitter), `SqliteCatalogRepository` `getLong` vs null, e `classification-rules.md:53` obsoleto | `medium` / `rejected` | Confermati `"sott’oli"`, `hasVeganFoodAnchor`, `"senza"` splitter (dopo frasi neutre) e `rs.getObject` in `CatalogAcceptanceSupport.kt:142`; la modifica alla sola doc di spec (`classification-rules.md:53`) va rigettata per regola di review. | `patch` (codice); doc spec `rejected` |
| `BH-11` | Copertura test mancante per hint L1, modificatori `DRIED`/`FRESH`/`BABY`/`NON_FOOD_*`, limiti `searchSimilarProducts` (`CategorySuggestionEngineTest.kt`) | `medium` | Confermato: allineato con `VG-1..VG-6` e i fix ai bug trovati. | `patch` |
| `EC-1` | `headResolvedSelfContained` calcolato prima di `scoreSingleWordLexicon` su `"pesto di rucola"` (`CategorySuggestionEngine.kt:80-96`) | `high` | Stessa causa radice di `BH-4`: la coda `"rucola"` non viene smorzata su teste singole risolte dal lessico. | `patch` |
| `EC-2` | `prepIndex` usa `indexOfFirst` senza `i > 0` su `"in barattolo di vetro"` (`SemanticCategoryLexicon.kt:251-252`) | `low` | Confermato: una preposizione iniziale all'indice 0 annulla lo split della preposizione successiva (`"di"`). Fix di 1 riga. | `patch` |
| `EC-3` | Query tipo `"bio di soia"` con head vuoto dopo filtro dietetico imposta `headTokens = contentTokens` con `hasPrepositionSplit = true` (`SemanticCategoryLexicon.kt:264-273`) | `medium` | Confermato: svuota la distinzione head/tail mantenendo attivo `hasPrepositionSplit`. | `patch` |
| `EC-4` | `"cornetti integrali bio"` manca `multiTerms` e ricade su `"cornetti"` (`Legumi freschi` `0.97`) (`SemanticCategoryLexicon.kt:888-889`) | `high` | Confermato, stessa causa radice di `BH-2`. | `patch` |
| `EC-5` | Inflection unidirezionale manca singolari `"biscotto"`, `"torta di mela fresca"` (`CategorySuggestionEngine.kt:358-426`) | `high` | Confermato, stessa causa radice di `BH-3`. | `patch` |
| `EC-6` | `"pesci"` inflette su `"pesca"` via `-i -> -a` (`SemanticCategoryLexicon.kt:435-441`) | `high` | Confermato: in italiano il plurale `-i` non deriva da singolare `-a` nel lessico alimentare e manda `"pesci"` in `Frutta a nocciolo` (`0.86`). | `patch` |
| `EC-7` | `usedDiminutiveOnly` scatta anche se un altro token ha avuto `directMatch` (`CategorySuggestionEngine.kt:588-612`) | `medium` | Confermato: il flag si attiva su un solo token diminutivo anziché solo quando tutti i token matchati sono diminutivi. | `patch` |
| `EC-8` | Match sul solo token modificatore (`"surgelati"`, `"in scatola"`, `"fresco"`) imposta `hasBaseSignal = true` (`CategorySuggestionEngine.kt:474-700`) | `high` | Confermato: `"gyoza surgelati"` / `"xzqwert surgelato"` ottiene `0.86+ HIGH` per match solo su token modificatore. | `patch` |
| `EC-9` | `"frutta secca"` e `"secchio"` attivano `ContextModifierKind.DRIED` (`SemanticCategoryLexicon.kt:331-336`) | `medium` | Confermato: `"secca"` in `"frutta secca"` spinge `Frutta essiccata` oltre `Frutta a guscio`; `"secchio"` inizia per `"secc"`. | `patch` |
| `EC-10` | `"latte fresco in vetro"` attiva `CANNED_OR_JARRED` e penalizza `Latte fresco` (`-0.35`) (`SemanticCategoryLexicon.kt:315-329`) | `medium` | Confermato: `"in vetro"` penalizza latte/yogurt/succo freschi. | `patch` |
| `EC-11` | `"detergente intimo"` / `"detergente viso"` / `"latte detergente"` attiva `NON_FOOD_CLEANING` invece di `NON_FOOD_PERSONAL` (`SemanticCategoryLexicon.kt:349-387`) | `high` | Confermato: `detergent*` finisce in pulizia casa e scarta la cura personale su cosmetici/detergenti non esatti. | `patch` |
| `EC-12` | `"simile agli asparagi surgelati"` salta proiezione contesto e head damping in `applyHint` (`CategorySuggestionEngine.kt:964-983`) | `high` | Confermato, stessa causa radice di `VG-Other-1` e `BH-5`. | `patch` |
| `EC-13` | `"reparto formaggi freschi"` fallisce match L2 `"Formaggi"` per controllo `overlap == hintTokens.size` (`CategorySuggestionEngine.kt:898-905`) | `medium` | Confermato: un qualificatore extra (`"freschi"`) impedisce il match sul nodo L2 `"Formaggi"`. | `patch` |
| `EC-14` | `searchSimilarProducts("piselli  freschi")` mantiene doppio spazio verso `CatalogRepository.search` (`CategorySuggestionEngine.kt:250-254`) | `low` | Confermato: doppio spazio interno impedisce il `LIKE` SQLite/Room nonostante il query sia valida. Fix di 1 riga. | `patch` |
| `EC-15` | `isDanglingSynonym` omette `" a"` e apostrofi troncati (`"dell'"`) (`SemanticCategoryLexicon.kt:117-120`) | `high` | Confermato, stessa causa radice di `VG-Other-2`. | `patch` |
| `EC-16` | `normalizeKey` omette apostrofo curvo plurale `"sott’oli"` (`SemanticCategoryLexicon.kt:178-182`) | `low` | Confermato: `"sott’oli"` si spezza in `"sott oli"`. Fix di 1 riga. | `patch` |
| `EC-17` | `SqliteCatalogRepository.getAllProducts()` usa `rs.getLong` restituendo `0L` invece di `null` su `LEFT JOIN` NULL (`CatalogAcceptanceSupport.kt:142-144`) | `low` | Confermato: diverge da Room su righe orfane. Fix di 2 righe. | `patch` |

## Design Notes

- **Burrata in `catalog.db`**: in `catalog.db` l'L3 `[84]` si chiama `"Mozzarella, burrata e fiordilatte"` (mentre `[85]` è `"Ricotta e altri formaggi freschi"`). Il lessico mapperà `"burrata"` / `"stracciatella"` direttamente a `"Mozzarella, burrata e fiordilatte"` (il L3 esatto del catalogo reale!), mentre `"primo sale"` / `"robiola fresca"` a `"Ricotta e altri formaggi freschi"`.
- **Scoring anti-falso-amico**: un match di radice parziale su `CANONICAL_PRODUCT` non può superare un match esatto/principale nel `SemanticCategoryLexicon` salvo intervento di un `CONTEXT_MODIFIER` esplicito (es. `surgelat*`, `scatola`, `secc*`).
- **Indizio vocale su reparto (`hint`)**: se `hint` contiene il nome o i token di un L1/L2/L3 (es. `"surgelati"`, `"formaggi"`, `"pulizia casa"`), applica un boost forte su quel ramo selezionando l'L3 più coerente col prodotto (o l'L3 generico / più popolato del ramo).

## Verification

**Commands:**
- `./gradlew :app:testDebugUnitTest --no-daemon -Dorg.gradle.jvmargs="-Xmx2g -Dfile.encoding=UTF-8"` -- expected: `BUILD SUCCESSFUL` con tutti i test esistenti e i nuovi test `CategorySuggestionEngineTest` verdi.
