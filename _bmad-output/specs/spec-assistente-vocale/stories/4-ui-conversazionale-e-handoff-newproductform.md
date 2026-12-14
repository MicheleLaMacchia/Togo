---
story_id: '4'
title: 'UI conversazionale VoiceAssistantSheet, ViewModel e handoff NewProductForm'
status: 'done'
spec_file: '_bmad-output/specs/spec-assistente-vocale/SPEC.md'
stories_file: '_bmad-output/specs/spec-assistente-vocale/stories.yaml'
baseline_revision: 'b62cab6dae74229f65ddbbc54f56d64552681613'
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

# Story 4: UI conversazionale `VoiceAssistantSheet`, `ViewModel` e handoff diretto `NewProductForm`

## Intent

Costruire l'unico pannello conversazionale `VoiceAssistantSheet` e il suo orchestratore `VoiceAssistantViewModel`, integrando mutua esclusione TTS/STT, bottoni touch di emergenza, chip live dei campi raccolti, collegamento in `ActiveListScreen`/`MainActivity`/`PresentationModule` e handoff diretto a `NewProductForm` dentro `AddItemBottomSheet`/`AddItemViewModel` per i prodotti non trovati in catalogo.

## Scope

- **Incluso:**
  - `presentation/voice/VoiceAssistantUiState.kt` e `VoiceAssistantViewModel.kt`: orchestrazione ciclo conversazionale tra `VoiceDialogEngine`, `TextToSpeechGateway`, `ConversationalVoiceGateway` e `UserAttributeRepository`, senza alcun riferimento diretto ai repository catalogo/lista in `presentation/voice/`.
  - `presentation/voice/VoiceAssistantSheet.kt`: unico `ModalBottomSheet` con `dialogAccessibilityModifier`, prompt corrente, trascrizione parziale/ascolto live con indicatore RMS, badge campi raccolti in bozza, chip disambiguazione (max 5 + `"Nuovo prodotto"`), azioni duplicato Opzione A, conferma finale, e controlli touch **Muto**, **Salta**, **Fatto/Conferma**, **Inserisci a mano**, **Annulla**, **Riprova**, usando esclusivamente token `TogoTheme`.
  - `presentation/additem/AddItemViewModel.kt` e `AddItemBottomSheet.kt`: parametro opzionale retrocompatibile `initialOpenNewProductForm: Boolean = false` per aprire direttamente `NewProductForm` precompilando `newProductName` ed eventuali quantità/unità/marca/variante/conservazione estratti dalla voce, applicati automaticamente subito dopo la creazione del prodotto canonico.
  - `di/PresentationModule.kt`, `MainActivity.kt`, `presentation/activelist/ActiveListScreen.kt`: collegamento del nuovo assistente vocale al FAB microfono nella sola pagina Spesa preservando temporaneamente la compilazione dei test legacy fino al cleanup di Story 5.
  - Test Robolectric UI/ViewModel (`VoiceAssistantViewModelTest`, `VoiceAssistantSheetTest`, `AddItemViewModelNewProductHandoffTest`, `KoinModuleTest`, `DarkModeTokenUsageTest`, `VoicePrivacyAuditTest`).
- **Escluso:**
  - Rimozione definitiva di `VoiceBottomSheet*`/`VoiceConfirmationSheet*` e migrazione dei test E2E legacy (`test04`, `ActiveListAccessibilityTest`) gestiti nella Story 5.

## Code Map

- `app/src/main/java/it/togo/app/presentation/voice/VoiceAssistantUiState.kt` -- stato UI e evento `VoiceManualHandoff`.
- `app/src/main/java/it/togo/app/presentation/voice/VoiceAssistantViewModel.kt` -- orchestratore audio/FSM TTS + STT + touch.
- `app/src/main/java/it/togo/app/presentation/voice/VoiceAssistantSheet.kt` -- unico sheet conversazionale accessibile in `TogoTheme`.
- `app/src/main/java/it/togo/app/presentation/additem/AddItemViewModel.kt` e `AddItemBottomSheet.kt` -- apertura diretta `NewProductForm` da handoff vocale.
- `app/src/main/java/it/togo/app/presentation/activelist/ActiveListScreen.kt`, `MainActivity.kt`, `di/PresentationModule.kt` -- wiring completo dell'assistente.

## Tasks & Acceptance

**Execution:**
- [x] `app/src/main/java/it/togo/app/presentation/voice/VoiceAssistantUiState.kt` e `VoiceAssistantViewModel.kt` -- orchestrare TTS -> anti-eco -> STT -> `VoiceDialogEngine`, mute, touch actions ed handoff.
- [x] `app/src/main/java/it/togo/app/presentation/voice/VoiceAssistantSheet.kt` -- implementare l'interfaccia conversazionale 100% token `TogoTheme` e accessibilità `dialogAccessibilityModifier`.
- [x] `app/src/main/java/it/togo/app/presentation/additem/AddItemViewModel.kt` e `AddItemBottomSheet.kt` -- aggiungere `initialOpenNewProductForm` e prefill completo post-creazione prodotto.
- [x] `app/src/main/java/it/togo/app/di/PresentationModule.kt`, `MainActivity.kt`, `ActiveListScreen.kt` -- collegare `VoiceAssistantViewModel` e `VoiceAssistantSheet` al flusso Spesa e permesso microfono.
- [x] `app/src/test/java/it/togo/app/presentation/voice/VoiceAssistantViewModelTest.kt`, `VoiceAssistantSheetTest.kt`, `AddItemViewModelNewProductHandoffTest.kt` -- verificare orchestrazione audio, UI sheet, handoff diretto, dark mode e privacy audit.

**Acceptance Criteria:**
- Given sessione avviata sul FAB microfono, when il dialogo avanza tra disambiguazione, quantità, marca, duplicato o conferma finale, then la UI aggiorna live domanda, bozza raccolta e controlli contestuali, parlando e poi ascoltando dopo buffer anti-eco.
- Given click su Muto, Salta, Fatto, Inserisci a mano o Annulla, then TTS/STT si fermano immediatamente e la FSM avanza/chiude senza perdere coerenza.
- Given prodotto assente dal catalogo, when l'assistente emette `VoiceManualHandoff`, then `AddItemBottomSheet` si apre direttamente su `NewProductForm` con `newProductName` precompilato e dopo la creazione mantiene eventuali quantità/marca/variante.
- Given `VoicePrivacyAuditTest`, `DarkModeTokenUsageTest` e `KoinModuleTest`, then tutti restano verdi.

## Implementation Notes
- `VoiceAssistantViewModel` gestisce turni atomici (`turnSessionCounter` + `activeTurnJob`) assicurando che ogni azione touch (`Salta`, `Fatto`, `Annulla`, scelta chip/duplicato, `Inserisci a mano`, `Muto`) interrompa subito audio TTS/STT evitando race condition.
- `listenSingleTurn` sottoscrive lo stato microfono con `CoroutineStart.UNDISPATCHED` e un flag `sawActive`, così il buffer anti-eco (`180 ms` in `Idle`) non viene mai scambiato per chiusura anticipata dell'ascolto.
- `AddItemViewModel` e `AddItemBottomSheet` espongono `initialOpenNewProductForm = true` preservando `brand`, `variant`, `condition`, `quantity` e `unit` in `VoicePrefill` oltre la creazione del nuovo prodotto.

## Spec Change Log
- Nessuna deviazione rispetto a `SPEC.md`; i componenti legacy restano temporaneamente tollerati come fallback nullable in `ActiveListScreen` per completare la rimozione pulita nella Story 5.

## Review Triage Log
- Sostituito `rememberInfiniteTransition` con `animateFloatAsState` nell'icona microfono di `VoiceAssistantSheet` (allineato a `VoiceFab`) evitando stalli frame sui test Compose UI.
- Usato `performSemanticsAction(SemanticsActions.OnClick)` in `VoiceAssistantSheetTest` per i nodi dentro `ModalBottomSheet` su Robolectric.

## Verification

**Commands:**
- `ANDROID_HOME=/opt/android-sdk ./gradlew :app:testDebugUnitTest --init-script /home/antigravity/.gradle/init.d/maven-mirror.gradle --console=plain -Dorg.gradle.jvmargs="-Xmx2g -Dfile.encoding=UTF-8" --tests "it.togo.app.presentation.voice.VoiceAssistant*" --tests "it.togo.app.presentation.additem.AddItemViewModelNewProductHandoffTest" --tests "it.togo.app.presentation.additem.AddItemViewModelVoicePrefillTest" --tests "it.togo.app.privacy.VoicePrivacyAuditTest" --tests "it.togo.app.ui.theme.DarkModeTokenUsageTest" --tests "it.togo.app.di.KoinModuleTest"` -- `BUILD SUCCESSFUL` (`36` tests totali across 7 suite, `0` failures, `0` errors, `0` skipped).

