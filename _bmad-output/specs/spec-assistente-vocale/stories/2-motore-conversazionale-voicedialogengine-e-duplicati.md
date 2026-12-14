---
story_id: '2'
title: 'Motore conversazionale VoiceDialogEngine e risoluzione duplicati'
status: 'done'
spec_file: '_bmad-output/specs/spec-assistente-vocale/SPEC.md'
stories_file: '_bmad-output/specs/spec-assistente-vocale/stories.yaml'
baseline_revision: '5ca995badba4ab00854d5abd969c342cee7b5e76'
capabilities:
  - 'CAP-1'
  - 'CAP-2'
  - 'CAP-3'
  - 'CAP-4'
  - 'CAP-5'
frozen: false
---

# Story 2: Motore conversazionale `VoiceDialogEngine` e risoluzione duplicati

## Intent

Costruire in `domain` (puro Kotlin, senza dipendenze Android) la macchina a stati conversazionale `VoiceDialogEngine`, il parser/classificatore dei turni `VoiceTurnParser`, il generatore di frasi TTS `VoicePromptBuilder` e il caso d'uso `ResolveShoppingItemDuplicateUseCase` per gestire l'intero dialogo vocale fino al salvataggio su `ShoppingListRepository` o all'handoff verso `NewProductForm`.

## Scope

- **Incluso:**
  - `ResolveShoppingItemDuplicateUseCase` con controlli `canSum`, conversione unità compatibili via `StandardUnit.convert`, merge attributi su `SUM`, sostituzione su `REPLACE`, nuova riga su `SEPARATE`, no-op su `CANCEL`, risoluzione `level3Id` (`AssignCanonicalCategoryUseCase`) e memorizzazione best-effort in `UserAttributeRepository`.
  - `VoiceDialogModels.kt` con `VoiceDialogStep`, `VoiceDialogSnapshot`, `VoiceDraftItem` e risultati strutturati dei turni.
  - `VoiceTurnParser` per classificare intenzioni di controllo (`sì/confermo`, `no/annulla`, `salta/niente`, `basta/fatto`, `nuovo prodotto/inserisci a mano`), scelta disambiguazione (ordinali `1..5` + keyword), risposta quantità (`due -> 2 pezzi`), risposte marca/variante/conservazione (pulizia prefissi, match `conditionOptions`) e scelta duplicati (`somma`, `sostituisci`, `aggiungi a parte`, `annulla`).
  - `VoicePromptBuilder` per frasi TTS naturali in italiano, disambiguazione fino a 3 candidati, domanda opzione A integrata su duplicato e conferma esplicita `"Confermi di aggiungere <Prodotto>[, <qty unit>][, <marca>][, <variante>][, <conservazione>]?"`.
  - `VoiceDialogEngine` con gestione retry (max 2 ripetizioni per step -> pausa su controlli touch), controllo diretto touch (`selectCandidate`, `skipCurrentStep`, `finishEarlyOrConfirm`, `selectDuplicateOption`, `requestManualInput`, `cancel`, `retryPausedStep`).
  - Binding in `DomainModule.kt` e test unitari JVM esaustivi (incluso `KoinModuleTest`).
- **Escluso:**
  - Gateway Android `TextToSpeech` e `SpeechRecognizer` (Story 3).
  - UI Jetpack Compose `VoiceAssistantSheet` e `VoiceAssistantViewModel` (Story 4).
  - Test E2E Robolectric e rimozione vecchi sheet (Story 5).

## Code Map

- `app/src/main/java/it/togo/app/domain/usecase/ResolveShoppingItemDuplicateUseCase.kt` -- gestione salvataggio/duplicati con `SUM`, `REPLACE`, `SEPARATE`, `CANCEL` e `UserAttributeRepository.remember`.
- `app/src/main/java/it/togo/app/domain/voice/VoiceDialogModels.kt` -- `VoiceDialogStep`, `VoiceDialogSnapshot`, `VoiceDraftItem`.
- `app/src/main/java/it/togo/app/domain/voice/VoiceTurnParser.kt` -- classificatore intenzioni e parser turni conversazionali in italiano.
- `app/src/main/java/it/togo/app/domain/voice/VoicePromptBuilder.kt` -- generazione prompt TTS, conferma e messaggi duplicato (Opzione A).
- `app/src/main/java/it/togo/app/domain/voice/VoiceDialogEngine.kt` -- macchina a stati conversazionale pura.
- `app/src/main/java/it/togo/app/di/DomainModule.kt` -- registrazione use case e componenti domain in Koin.
- `app/src/test/java/it/togo/app/domain/usecase/ResolveShoppingItemDuplicateUseCaseTest.kt` -- test JVM risoluzione duplicati e salvataggio.
- `app/src/test/java/it/togo/app/domain/voice/VoiceTurnParserTest.kt` e `VoiceDialogEngineTest.kt` -- test JVM parser turni, prompt e transizioni FSM complete.

## Tasks & Acceptance

**Execution:**
- [x] `app/src/main/java/it/togo/app/domain/usecase/ResolveShoppingItemDuplicateUseCase.kt` -- implementare `findActiveDuplicate`, `canSum`, `saveNew` e `resolveDuplicate` -- soddisfa CAP-5 senza corrompere unità incompatibili.
- [x] `app/src/main/java/it/togo/app/domain/voice/VoiceDialogModels.kt` -- definire `VoiceDialogStep`, `VoiceDialogSnapshot`, `VoiceDraftItem` e intenzioni di turno.
- [x] `app/src/main/java/it/togo/app/domain/voice/VoiceTurnParser.kt` -- implementare classificazione comandi e parsing risposte su ogni step della FSM.
- [x] `app/src/main/java/it/togo/app/domain/voice/VoicePromptBuilder.kt` -- generare i testi TTS per disambiguazione, domande opzionali, duplicato Opzione A e conferma finale.
- [x] `app/src/main/java/it/togo/app/domain/voice/VoiceDialogEngine.kt` -- implementare tutte le transizioni della FSM (0 match -> handoff, >1 -> disambiguazione, turni opzionali con salto/basta, duplicato, conferma sì/no, max 2 retry -> pausa).
- [x] `app/src/main/java/it/togo/app/di/DomainModule.kt` -- esporre i nuovi componenti nel modulo Koin `domainModule`.
- [x] `app/src/test/java/it/togo/app/domain/usecase/ResolveShoppingItemDuplicateUseCaseTest.kt`, `VoiceTurnParserTest.kt`, `VoiceDialogEngineTest.kt` -- testare ogni riga di transizione ed edge case su JVM.

**Acceptance Criteria:**
- Given un comando iniziale `"aggiungi la pizza"` su un catalogo con 3 match, when l'utente sceglie `"la prima"` -> `"due"` -> `"buitoni"` -> `"salta"` -> `"sì"`, then il dialogo passa da disambiguazione, assegna `2 PIECE`, genera `"Confermi di aggiungere Pizza Surgelata, 2 pezzi, Buitoni?"`, salva su repository e conclude con `"Aggiunto."`.
- Given `"confermi ...?"` e risposta `"no"`, when `VoiceDialogEngine` elabora il turno, then nessuna scrittura viene eseguita sul repository e lo stato diventa `Cancelled`.
- Given un prodotto già attivo con unità compatibili o incompatibili, when si arriva allo step finale, then viene chiesto il duplicato direttamente senza doppia conferma (Opzione A), con `"sommare"` offerto solo se `canSum == true`.
- Given 0 match in catalogo, when `VoiceDialogEngine` risolve la frase iniziale, then passa a `HandoffManualNewProduct` con nome e attributi estratti precompilati.
- Given 3 errori/silenzi consecutivi sullo stesso step (2 retry falliti), then lo stato passa a `RetryPaused` con `shouldListenNext = false` e nessun salvataggio automatico.

## Implementation Notes
- Implementata la FSM pura `VoiceDialogEngine` con `VoiceTurnParser`, `VoicePromptBuilder` e `ResolveShoppingItemDuplicateUseCase` senza alcun riferimento diretto a `CatalogRepository` o `ShoppingListRepository` all'interno dei sorgenti `domain/voice/` (preservando `VoicePrivacyAuditTest`).
- Aggiunto anche `pacco|pacchi` -> `StandardUnit.PACKAGE` in `VoiceCommandParser` così espressioni come `"aggiungi 2 pacchi di burrata al tartufo"` precompilano correttamente `prefillName = "Burrata al tartufo"` e unità `PACKAGE` nell'handoff manuale.
- Usato `getOrNull()` in `DomainModule` per le dipendenze opzionali (`UserAttributeRepository`, `AssignCanonicalCategoryUseCase`) preservando l'isolamento di `KoinGatewayBindTest`.

## Spec Change Log
- Nessuna deviazione rispetto a `SPEC.md` (`CAP-1`..`CAP-5`) e `state-machines.md`.

## Review Triage Log
- Corretta la visibilità Koin in `DomainModule` dove `it.togo...` collideva con il parametro implicito `it: Scope` di Koin (`single { ... }`).
- Verificato il passaggio dei `knownBrands` dall'esterno verso `VoiceDialogEngine.onUtterance(...)` per le marche definite dall'utente oltre a `ProductAttribute.defaultBrands`.

## Verification

**Commands:**
- `ANDROID_HOME=/opt/android-sdk ./gradlew :app:testDebugUnitTest --init-script /home/antigravity/.gradle/init.d/maven-mirror.gradle --console=plain -Dorg.gradle.jvmargs="-Xmx2g -Dfile.encoding=UTF-8" --tests "it.togo.app.domain.parser.VoiceCommandParserTest" --tests "it.togo.app.domain.usecase.ResolveShoppingItemDuplicateUseCaseTest" --tests "it.togo.app.domain.voice.VoiceTurnParserTest" --tests "it.togo.app.domain.voice.VoiceDialogEngineTest" --tests "it.togo.app.di.KoinModuleTest" --tests "it.togo.app.KoinGatewayBindTest" --tests "it.togo.app.privacy.VoicePrivacyAuditTest"` -- `BUILD SUCCESSFUL` (`71` tests totali across 7 suite, `0` failures, `0` errors, `0` skipped).

