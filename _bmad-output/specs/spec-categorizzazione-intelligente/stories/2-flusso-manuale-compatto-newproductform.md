---
title: 'Story 2: Flusso manuale compatto in NewProductForm con proposta pre-compilata e Simile a'
type: 'feature'
created: '2026-12-17'
status: 'in-progress'
route: 'dispatch'
review_loop_iteration: 0
baseline_commit: '17da370761ea28e4ff0483bfb50bcd9de63e3c49'
context:
  - '{project-root}/_bmad-output/specs/spec-categorizzazione-intelligente/SPEC.md'
  - '{project-root}/_bmad-output/specs/spec-categorizzazione-intelligente/classification-rules.md'
  - '{project-root}/_bmad-output/specs/spec-categorizzazione-intelligente/brownfield.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** Nel flusso manuale `NewProductForm`, creare un prodotto non in catalogo richiede di aprire e navigare a vuoto 3 dropdown `readOnly` (22 L1 / 100 L2 / 455 L3) senza alcuna proposta offline, né esempi, né ereditarietà da prodotti simili né parcheggio rapido.

**Approach:** Integrare `CategorySuggestionEngine` in `AddItemViewModel` / `AddItemUiState` e aggiornare `NewProductForm` (con un componente riusabile `CompactCategorySelector`) per pre-selezionare automaticamente `L1 › L2 › L3` con card compatta, esempi prodotti, fino a 2 chip alternative, ricerca `"Simile a…"`, sezione espandibile `"Modifica categoria"` (con proposta nuovo L3) e parcheggio `"Classifica dopo"`.

## Boundaries & Constraints

**Always:**
- Usare debounce leggero (200–250ms) sui cambi di `newProductName` dopo la apertura del form, senza mai sovrascrivere una categoria scelta manualmente dall'utente, via chip alternativa, via `"Simile a…"` o via `"Classifica dopo"`.
- Con confidenza `HIGH` o `MEDIUM`, pre-popolare `newProductLevel1Id`/`2Id`/`3Id` con la Top-1, mostrare la card compatta con esempi dell'L3, fino a 2 chip alternative rapide (`"L1 › L3"`), e tenere collassata `"Modifica categoria"`; mostrare la nota discreta `"Verifica la proposta"` se `MEDIUM`.
- Con confidenza `LOW`, lasciare non forzati `L1/L2/L3`, aprire subito i controlli evidenziando `"Simile a…"`, `"Classifica dopo"` e i 3 dropdown manuali.
- Utilizzare esclusivamente token `TogoTheme` (`togoColors()`, `togoTypography()`, `togoSpacing()`, `componentTokens()`), touch target ≥ `spacing.touchTargetMin` (48dp), `DialogProperties(usePlatformDefaultWidth = false)` invariato e semantica TalkBack esplicita.
- Mantenere retrocompatibilità dei default di costruttore/factory (`categorySuggestionEngine: CategorySuggestionEngine? = null`, `initialSuggestedLevel3Id: Long? = null`) e dei default di `NewProductForm(...)` per tutti i test esistenti.

**Never:**
- Chiamare API esterne o aggiungere `LazyColumn` annidate in `verticalScroll` (`NewProductForm` usa già `verticalScroll`).
- Usare `MaterialTheme.colorScheme` o colori hardcoded (`Color.White`, `Color.Black`, `Color(0x...)`) nei file `presentation/`.
- Spezzare i test esistenti di Story 7.1/7.2/handoff o i commenti marker di `WizardStepIndicatorTest.kt` in `AddItemBottomSheet.kt`.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|---|---|---|---|
| Apertura su prodotto noto al lessico (`HIGH`) | `SearchQueryChanged("fagiolini")` -> `ShowNewProductForm` (con engine) | `L1/L2/L3` pre-compilati (`Ortofrutta › Ortaggi freschi › Legumi freschi`), card + esempi `["Fave fresche", "Piselli freschi"]`, fino a 2 chip alt, `"Modifica categoria"` collassata, `"Crea prodotto"` subito abilitato | Se engine assente (`null`), L1/L2/L3 restano `null` e i dropdown restano aperti (compatibilità test legacy) |
| Debounce sul nome senza overwrite | Utente seleziona `"Simile a…"` o chip/dropdown, poi modifica `newProductName` | La selezione utente (`hasUserChosenCategory = true`) resta intatta anche dopo i 250ms del debounce | Cancellazione job precedente su nuova digitazione |
| Confidenza `LOW` | `newProductName = "xzqwert123"` (o nome vuoto) | `L1/L2/L3 = null`, `"Crea prodotto"` disabilitato, controlli `"Simile a…"`, `"Classifica dopo"` e dropdown subito espansi | Nessuna proposta forzata |
| `"Simile a…"` | Ricerca `"piselli"` (>= 2 char) -> tap su `"Piselli freschi"` | Popola contemporaneamente `L1/L2/L3`, carica esempi dell'L3 e mostra `"Da: Piselli freschi"` + imposta flag scelta utente | Se query < 2 char o nessun risultato, mostra lista vuota senza errori |
| `"Classifica dopo"` | Tap su `"Classifica dopo"` (Alimentare / Non alimentare) | Seleziona L1/L2/L3 di `"Alimentari da classificare"` o `"Non alimentari da classificare"` risolti dinamicamente e marca scelta utente | Fallback lookup per nome nella tassonomia caricata se engine null |
| Toggle `"Modifica categoria"` | Tap su `"Modifica categoria"` quando `HIGH`/`MEDIUM` | Espande i 3 dropdown `L1/L2/L3` già valorizzati + `"Proponi nuovo Livello 3"` (se L2 != null) | Cambio manuale L1 azzera L2/L3 e mantiene editor espanso |

</frozen-after-approval>

## Code Map

- `app/src/main/java/it/togo/app/presentation/additem/AddItemUiState.kt` -- campi stato per suggerimenti (`categorySuggestions`, `topSuggestionConfidence`, `suggestedCategoryExamples`, `selectedCategorySourceLabel`, `isNewProductCategoryExpanded`, `hasUserChosenNewProductCategory`, `similarProductQuery`, `similarProductResults`, `isSearchingSimilarProducts`, `unclassifiedFoodSuggestion`, `unclassifiedNonFoodSuggestion`) + nuovi `AddItemUiEvent` (`NewProductAlternativeChipSelected`, `ToggleNewProductCategoryEditor`, `SimilarProductQueryChanged`, `SimilarProductSelected`, `ClearSimilarProductSearch`, `NewProductParkUnclassifiedSelected`).
- `app/src/main/java/it/togo/app/presentation/additem/CompactCategorySelector.kt` -- nuovo composable riusabile (Story 2 e Story 5) solo `TogoTheme`: card compatta `L1 › L2 › L3`, badge confidenza/`"Da: <prodotto>"`, prodotti di esempio, fino a 2 chip alternative (`"L1 › L3"`), ricerca `"Simile a…"`, azioni `"Classifica dopo"` (Alimentari / Non alimentari), sezione espandibile `"Modifica categoria"` con i 3 `TaxonomyDropdown` pre-popolati e slot opzionale per `"Proponi nuovo Livello 3"`.
- `app/src/main/java/it/togo/app/presentation/additem/NewProductForm.kt` -- integra `CompactCategorySelector` mantenendo i default retrocompatibili dei parametri per `NewProductFormTest` e conservando inalterato il flusso Story 7.2 (`Proponi nuovo Livello 3`).
- `app/src/main/java/it/togo/app/presentation/additem/AddItemViewModel.kt` -- inject `categorySuggestionEngine: CategorySuggestionEngine? = null` e `initialSuggestedLevel3Id: Long? = null`; carica subito suggerimenti su `ShowNewProductForm` e `initializeVoiceNewProductHandoff`; debounce 220ms su `NewProductNameChanged` e `SimilarProductQueryChanged`; aggiorna esempi L3 quando l'utente cambia L3 manualmente/chip/simile/parcheggio; mantiene `forInsert`/`forEdit`.
- `app/src/main/java/it/togo/app/presentation/additem/AddItemBottomSheet.kt` -- passa i nuovi stati/eventi a `NewProductForm`, accetta `initialSuggestedLevel3Id: Long? = null` (default `null`) e risolve `GlobalContext.get().getOrNull<CategorySuggestionEngine>()`. Preserve comment markers `"Progress indicator"` and `"Contenuto step"`.
- `app/src/main/java/it/togo/app/di/PresentationModule.kt` -- passa `categorySuggestionEngine = getOrNull<CategorySuggestionEngine>()` a `AddItemViewModel(...)`.
- `app/src/test/java/it/togo/app/presentation/additem/AddItemViewModelNewProductTest.kt` & `NewProductFormTest.kt` & `EndToEndRegressionTest.kt` -- nuovi test ViewModel e UI Compose per vista compatta, debounce/no-overwrite, chip, `"Simile a…"`, `"Classifica dopo"`, confidenza `LOW`, e aggiornamento `test05` per aprire `"Modifica categoria"` se collassata su `"Quinoa arcobaleno"`.

## Tasks & Acceptance

**Execution:**
- [ ] `app/src/main/java/it/togo/app/presentation/additem/AddItemUiState.kt` -- aggiungere stato ed eventi per vista compatta, chip alternative, `"Simile a…"` e `"Classifica dopo"` -- contratto stato/eventi tra `AddItemViewModel` e UI.
- [ ] `app/src/main/java/it/togo/app/presentation/additem/AddItemViewModel.kt` -- collegare `CategorySuggestionEngine` (suggerimento iniziale, debounce 220ms senza overwrite, chip, `"Simile a…"`, `"Classifica dopo"`, esempi L3, `initialSuggestedLevel3Id`) -- implementa CAP-2 e CAP-3 nel ViewModel preservando i fake/test esistenti.
- [ ] `app/src/main/java/it/togo/app/presentation/additem/CompactCategorySelector.kt` + `NewProductForm.kt` -- creare il selettore compatto riusabile con soli token `TogoTheme`, touch target ≥ 48dp, semantica TalkBack, e integrarlo in `NewProductForm` senza rompere i chiamanti legacy -- soddisfa UI CAP-2/CAP-3 e riuso per Story 5.
- [ ] `app/src/main/java/it/togo/app/presentation/additem/AddItemBottomSheet.kt` + `app/src/main/java/it/togo/app/di/PresentationModule.kt` -- cablare `CategorySuggestionEngine` e i nuovi callback in Koin e nella sheet -- attiva la feature end-to-end nell'app.
- [ ] `app/src/test/java/it/togo/app/presentation/additem/NewProductFormTest.kt` + `AddItemViewModelNewProductTest.kt` + `app/src/test/java/it/togo/app/e2e/EndToEndRegressionTest.kt` -- coprire tutta la matrice I/O & edge case e mantenere verdi `DarkModeTokenUsageTest`, `KoinModuleTest` e `WizardStepIndicatorTest`.

**Acceptance Criteria:**
- Given `AddItemViewModel` con `CategorySuggestionEngine` reale/finto, when l'utente apre `NewProductForm` per `"fagiolini"`, then `L1/L2/L3` sono già pre-selezionati su `Legumi freschi`, la card compatta mostra esempi e alternative, e `"Crea prodotto"` è subito cliccabile senza aprire i 3 dropdown.
- Given `DarkModeTokenUsageTest`, `WizardStepIndicatorTest`, `KoinModuleTest` e tutta `:app:testDebugUnitTest`, when vengono eseguiti dopo l'implementazione, then tutti passano senza regressioni.

## Implementation Notes

- **WIP checkpoint (interrotto per limite quota):** implementazione e test di Story 2 scritti sul branch `feat/categorizzazione-intelligente` (`CompactCategorySelector.kt`, `NewProductForm.kt`, `AddItemUiState.kt`, `AddItemViewModel.kt`, `AddItemBottomSheet.kt`, `PresentationModule.kt`, `NewProductFormTest.kt`, `AddItemViewModelNewProductTest.kt`, `EndToEndRegressionTest.kt`, `DarkModeTokenUsageTest.kt`). Da riprendere eseguendo `./gradlew :app:testDebugUnitTest`, verifica diff/matrice (`step-03`) e review (`step-04`) a partire da `baseline_commit: 17da370761ea28e4ff0483bfb50bcd9de63e3c49`.

## Spec Change Log

## Review Triage Log

## Verification

**Commands:**
- `./gradlew :app:testDebugUnitTest --no-daemon -Dorg.gradle.jvmargs="-Xmx2g -Dfile.encoding=UTF-8"` -- expected: `BUILD SUCCESSFUL` con 0 fallimenti su tutti i test esistenti e i nuovi test di Story 2.
