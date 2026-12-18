# Stato attuale rilevante (brownfield)

Fatti del codice verificati su branch `dev` (commit `5772645`, base di `feat/categorizzazione-intelligente`) il 2026-12-17 che vincolano la realizzazione di `SPEC-categorizzazione-intelligente`.

## Catalogo e tassonomia (`catalog.db` + `data/`)

- `app/src/main/assets/catalog.db` contiene:
  - `TAXONOMY_LEVEL_1`: **22** righe
  - `TAXONOMY_LEVEL_2`: **100** righe
  - `TAXONOMY_LEVEL_3`: **455** righe
  - `CANONICAL_PRODUCT`: **892** righe
  - `SYNONYM`: **10.050** righe
- Sotto `Altri acquisti` (`id = 22`) › `Beni da classificare` esistono già i due L3 di parcheggio:
  - `Alimentari da classificare` (`id = 454`)
  - `Non alimentari da classificare` (`id = 455`)
  - Entrambi sono già risolti per nome (non solo ID) in `ActiveListViewModel.kt` e `ShareListUseCase.kt`.
- `CatalogRepository` (`app/src/main/java/it/togo/app/domain/repository/CatalogRepository.kt`) e `RoomCatalogRepository` (`app/src/main/java/it/togo/app/data/repository/RoomCatalogRepository.kt`) espongono già:
  - `getTaxonomy(): Flow<List<TaxonomyLevel>>`
  - `search(query: String): Flow<List<CanonicalProduct>>`
  - `searchCategories(query: String): Flow<List<CatalogCategoryResult>>`
  - `getByLevel3(level3Id: Long): List<CanonicalProduct>`
  - `insertProduct(name: String, level3Id: Long): CanonicalProduct` (salva `is_user_defined = 1`, genera il sinonimo accent-fold in `SYNONYM`, rilegge con i nomi L1/L2/L3)
  - `updateUserProduct(id: Long, name: String, level3Id: Long): Boolean` (aggiorna nome, `level3Id` e rigenera il sinonimo accent-fold).
- Per alimentare il motore offline `CategorySuggestionEngine` senza query N+1, potrebbe servire un metodo compatto su `CatalogRepository` / `CatalogDao` per leggere l'indice di prodotti canonici (o i primi N esempi per L3) in una singola query; verificare che tutti i fake nei test continuino a compilare tramite metodi di default o aggiornamento mirato.

## Flusso manuale di creazione e modifica (`presentation/additem/`)

- `NewProductForm` (`app/src/main/java/it/togo/app/presentation/additem/NewProductForm.kt`):
  - Oggi renderizza `OutlinedTextField` nome + 3 `TaxonomyDropdown` (`ExposedDropdownMenuBox` `readOnly`) obbligatori + blocco proposta nuovo L3 (Story 7.2) + bottoni `Annulla` / `Crea prodotto`.
  - `canCreate` richiede `name.isNotBlank() && level1Id != null && level2Id != null && level3Id != null && !busy`.
- `AddItemViewModel` (`app/src/main/java/it/togo/app/presentation/additem/AddItemViewModel.kt`):
  - Gestisce `handleShowNewProductForm()`, `initializeVoiceNewProductHandoff(command)`, `handleNewProductNameChanged(name)`, `handleNewProductLevel1/2/3Selected(...)`, `handleCreateNewProduct()`.
  - `loadTaxonomy()` carica già la tassonomia all'init del ViewModel.
  - Per la vista compatta di `NewProductForm`, `AddItemUiState` dovrà ospitare i suggerimenti correnti (`categorySuggestions`, `suggestionConfidence`, `inheritedFromProductName`, `isManualCategoryExpanded`, query e risultati di `"Simile a…"`).
  - La rigenerazione dei suggerimenti su digitazione di `newProductName` deve usare un debounce leggero (es. 200-250 ms) e **non sovrascrivere** una scelta manuale o `"Simile a…"` già effettuata esplicitamente dall'utente.
- Modifica voce esistente (`isEditMode == true`):
  - `initializeEditMode()` (`AddItemViewModel.kt:265-324`) apre direttamente allo step 2 (`Quantità e unità`) e carica `selectedProduct` con `isUserDefined`.
  - Oggi la correzione categoria (`ShowCategoryCorrection` → `CategoryCorrectionDialog`) è raggiungibile solo allo step 4 (`ConfirmStep`) e passa sempre da `CorrectCategoryUseCase`, che salva un override sulla singola voce + una `LearnedRule` invece di aggiornare `CANONICAL_PRODUCT`.
  - Per `CAP-6`, quando `isEditMode && selectedProduct.isUserDefined`, lo step 2 (o header persistente in edit mode) espone la categoria attuale + `"Cambia categoria"` usando il selettore compatto; su conferma si invoca `catalogRepository.updateUserProduct(product.id, product.name, newLevel3Id)` e si aggiorna `ShoppingItem.level3Id` (allineandolo al nuovo `level3Id` del prodotto) + si ricalcolano `compatibleUnits` e `selectedCategoryPath`.

## Flusso vocale (`domain/voice/` + `presentation/voice/`)

- `VoiceDialogEngine` (`app/src/main/java/it/togo/app/domain/voice/VoiceDialogEngine.kt`):
  - Oggi riceve `(commandParser, resolveVoiceProductUseCase, resolveDuplicateUseCase, turnParser, promptBuilder)`.
  - Per `CAP-4` e `CAP-5`, riceverà opzionalmente (con dipendenze iniettate via Koin) `categorySuggestionEngine`, `createCanonicalProductUseCase` e `catalogRepository` (o un collaboratore di dominio per risolvere `"simile a X"` e `"da classificare"`).
  - Righe `271-284` (`resolution.products.isEmpty()`) e `324-327` (`DisambiguationTurnResult.NewProduct`) oggi emettono subito `VoiceDialogStep.HandoffManualNewProduct`; andranno instradate verso `enterNewProductCategorization(...)` che produce `VoiceDialogStep.CategorizingNewProduct`.
  - Confermata la categoria, chiama `createCanonicalProductUseCase(name, level3Id, confirmDuplicate = true)` (o gestisce eventuale duplicato esatto riusando il prodotto esistente in quel L3) e poi invoca `initializeProductDraft(...)` con il `CanonicalProduct` appena ottenuto, riutilizzando al 100% la pipeline esistente di quantità, attributi, duplicati e conferma finale!
- `VoiceAssistantViewModel` (`app/src/main/java/it/togo/app/presentation/voice/VoiceAssistantViewModel.kt`) e `VoiceAssistantSheet` (`app/src/main/java/it/togo/app/presentation/voice/VoiceAssistantSheet.kt`):
  - Esporranno le azioni touch per `CategorizingNewProduct` (es. `onCategorySuggestionSelected(suggestion)`, `onParkUnclassified(isFood)`), riusando `onOpenManualInput()` per l'handoff esplicito verso `NewProductForm`.
- `ActiveListScreen.kt` (`lines 268-274, 329-341`):
  - Raccoglie `voiceAssistantViewModel.manualHandoff` e apre `AddItemBottomSheet(initialVoiceCommand = ..., initialOpenNewProductForm = ...)`. Estendendo `VoiceManualHandoff` con `suggestedLevel3Id: Long? = null` si conserva l'eventuale proposta anche nel passaggio a mano.

## DI, permessi, design system e suite di test

- `AndroidManifest.xml` (`app/src/main/AndroidManifest.xml`): soli permessi `VIBRATE` e `RECORD_AUDIO`; nessun `INTERNET`.
- `DomainModule.kt` (`app/src/main/java/it/togo/app/di/DomainModule.kt`): registra `VoiceDialogEngine`, `CreateCanonicalProductUseCase`, ecc. Ogni nuovo servizio di dominio va registrato qui; `KoinModuleTest` verifica l'intero grafo DI.
- `DarkModeTokenUsageTest`: verifica che nessun file Compose in `presentation/` usi colori hardcoded fuori da `TogoTheme`.
- I Dialog/Sheet con `OutlinedTextField` devono usare `DialogProperties(usePlatformDefaultWidth = false)` e `dialogAccessibilityModifier(...)` per compatibilità Robolectric e TalkBack.
- Test esistenti da aggiornare/allineare (perché oggi verificano il vecchio handoff automatico a 0 match):
  - Test unitari su `VoiceDialogEngine` e `VoiceAssistantViewModel`
  - Test UI su `NewProductForm` e `AddItemViewModel`
  - `EndToEndRegressionTest` (verificare eventuali assertion sull'handoff vocale automatico).
