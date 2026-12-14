---
story_id: '5'
title: 'Test E2E end-to-end assistente vocale e pulizia vecchi sheet'
status: 'done'
spec_file: '_bmad-output/specs/spec-assistente-vocale/SPEC.md'
stories_file: '_bmad-output/specs/spec-assistente-vocale/stories.yaml'
baseline_revision: 'dfd0f0ef94467b1e44337835dd15bd30a6d27e14'
capabilities:
  - 'CAP-1'
  - 'CAP-2'
  - 'CAP-3'
  - 'CAP-4'
  - 'CAP-5'
  - 'CAP-6'
  - 'CAP-7'
frozen: false
---

# Story 5: Test E2E end-to-end assistente vocale e pulizia vecchi sheet

## Intent

Coprire con test end-to-end Robolectric contro `MainActivity` e `catalog.db` reale l'intero flusso conversazionale dell'assistente vocale (disambiguazione, default `PIECE`, attributi opzionali, conferma `"sì"`/`"no"`, duplicati Opzione A, prodotto mancante -> `NewProductForm` precompilato, muto/resilienza), eliminare i vecchi componenti sostituiti (`VoiceBottomSheet*`, `VoiceConfirmationSheet*`, `VoiceResilienceViewModel`) e certificare l'intera suite di test + build APK debug + lint.

## Scope

- **Incluso:**
  - `app/src/test/java/it/togo/app/e2e/EndToEndRegressionTest.kt`: riscrittura `test04` sul flusso conversazionale completo con gateway TTS/STT scriptati su Koin reale e DB Room reale (`aggiungi la pizza` -> disambiguazione -> `"due"` -> `"Buitoni"` -> `"salta"` -> `"Confermi di aggiungere Pizza Surgelata, 2 pezzi, Buitoni?"` -> `"sì"` -> `"Aggiunto."` + declino `"no"` + duplicato `"somma"` + `"burrata al tartufo"` -> `NewProductForm` precompilato).
  - Rimozione file obsoleti di produzione e test: `VoiceBottomSheet*`, `VoiceConfirmationSheet*`, `VoiceResilienceViewModel*` e `VoiceTextLifecycleTest.kt` (coperto dai test su `VoiceAssistantViewModel`).
  - Pulizia `MainActivity.kt`, `PresentationModule.kt`, `ActiveListScreen.kt`, `VoiceFab.kt`, `DarkModeTokenUsageTest.kt`, `DarkModeComposeTest.kt`, `ZeroUnconfirmedChangesTest.kt`, `ActiveListAccessibilityTest.kt`.
  - Verifica completa finale: `cleanTestDebugUnitTest`, `testDebugUnitTest`, `lintDebug`, `assembleDebug`.
- **Escluso:**
  - Nuove feature funzionali oltre `SPEC.md`.

## Code Map

- `app/src/test/java/it/togo/app/e2e/EndToEndRegressionTest.kt` -- nuovi test E2E conversazionali `test04*`.
- `app/src/main/java/it/togo/app/presentation/activelist/ActiveListScreen.kt`, `MainActivity.kt`, `di/PresentationModule.kt`, `VoiceFab.kt` -- firma e wiring puliti sul solo `VoiceAssistantViewModel`.
- `app/src/test/java/it/togo/app/acceptance/ZeroUnconfirmedChangesTest.kt`, `presentation/activelist/DarkModeComposeTest.kt`, `ActiveListAccessibilityTest.kt`, `ui/theme/DarkModeTokenUsageTest.kt` -- aggiornamento riferimenti sul nuovo assistente.
- Rimozioni: `VoiceBottomSheet*.kt`, `VoiceConfirmationSheet*.kt`, `VoiceResilienceViewModel*.kt`, `VoiceTextLifecycleTest.kt`.

## Tasks & Acceptance

**Execution:**
- [x] `app/src/main/java/it/togo/app/presentation/activelist/ActiveListScreen.kt`, `MainActivity.kt`, `di/PresentationModule.kt`, `VoiceFab.kt` -- rimuovere parametri e binding legacy e consolidare sul solo `VoiceAssistantViewModel`.
- [x] Rimuovere i file obsoleti `VoiceBottomSheet*`, `VoiceConfirmationSheet*`, `VoiceResilienceViewModel*` e `VoiceTextLifecycleTest.kt`.
- [x] Aggiornare `DarkModeTokenUsageTest.kt`, `DarkModeComposeTest.kt`, `ZeroUnconfirmedChangesTest.kt`, `ActiveListAccessibilityTest.kt` ai nuovi componenti `VoiceAssistant*` / `VoiceDialogEngine`.
- [x] `app/src/test/java/it/togo/app/e2e/EndToEndRegressionTest.kt` -- implementare i test E2E conversazionali completi contro Room/`catalog.db` reale.
- [x] Eseguire verifica completa finale (`cleanTestDebugUnitTest`, `testDebugUnitTest`, `lintDebug`, `assembleDebug`).

**Acceptance Criteria:**
- Given `MainActivity` reale con `catalog.db`, when `test04*` simula i turni vocali per pizza, duplicati, declino `"no"` e `"burrata al tartufo"`, then tutti gli scenari E2E passano su Robolectric verificando salvataggi DB, TTS pronunciati e chiusura/handoff delle sheet.
- Given la codebase dopo il cleanup, when si esegue ricerca statica su `VoiceBottomSheet`/`VoiceConfirmationSheet`, then non restano file morti né binding Koin obsoleti.
- Given l'intera suite `:app:cleanTestDebugUnitTest :app:testDebugUnitTest :app:lintDebug :app:assembleDebug`, then termina con 0 failure, 0 errori, 0 skipped e produce un APK debug valido.

## Implementation Notes
- Consolidati `MainActivity`, `PresentationModule`, `ActiveListScreen` e `VoiceFab` su `VoiceAssistantViewModel` / `VoiceAssistantSheet`, eliminando 7 file obsoleti di produzione e 4 file di test legacy sostituiti.
- Implementati in `EndToEndRegressionTest` (`test04` e `test04b`) i flussi end-to-end contro `MainActivity` + `TogoDatabase` + `catalog.db` reali: disambiguazione `"pizza"`, unità default `PIECE` (`"due"` -> `2 pz`), marca `"Buitoni"`, conferma `"Confermi di aggiungere Pizza Surgelata, 2 pezzi, Buitoni?"` + `"sì"` -> `"Aggiunto."`, declino `"no"`, somma duplicato `"Aggiornato."` e handoff diretto a `NewProductForm` per `"burrata al tartufo"`.

## Spec Change Log
- Nessuna deviazione rispetto a `SPEC.md` (`CAP-1`..`CAP-7`).

## Review Triage Log
- Aggiornato `ZeroUnconfirmedChangesTest` con parsing a bilanciamento graffe per verificare i soli due punti di scrittura confermata in `VoiceDialogEngine` (`saveNewConfirmed`, `saveDuplicateResolution`).
- Aggiornati `DarkModeTokenUsageTest` e `DarkModeComposeTest` per coprire `VoiceAssistantSheet` e verificare zero residui statici su `VoiceBottomSheet*` / `VoiceConfirmationSheet*` (`rg` = 0 match).

## Verification

**Commands:**
- `ANDROID_HOME=/opt/android-sdk ./gradlew :app:cleanTestDebugUnitTest :app:testDebugUnitTest :app:lintDebug :app:assembleDebug --init-script /home/antigravity/.gradle/init.d/maven-mirror.gradle --console=plain -Dorg.gradle.jvmargs="-Xmx2g -Dfile.encoding=UTF-8"` -- `BUILD SUCCESSFUL in 4m 51s` (`SUITES=97 TOTAL_TESTS=787 FAILURES=0 ERRORS=0 SKIPPED=0`, `lintDebug` passato, `app/build/outputs/apk/debug/app-debug.apk` 19M generato).

