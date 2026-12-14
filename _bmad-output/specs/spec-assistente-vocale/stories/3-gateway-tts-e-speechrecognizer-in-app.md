---
story_id: '3'
title: 'Gateway Android TextToSpeech e SpeechRecognizer in-app'
status: 'done'
spec_file: '_bmad-output/specs/spec-assistente-vocale/SPEC.md'
stories_file: '_bmad-output/specs/spec-assistente-vocale/stories.yaml'
baseline_revision: '8acb08106c702f8cb2b391a4bcdff2dd36b7357b'
capabilities:
  - 'CAP-1'
  - 'CAP-2'
  - 'CAP-3'
  - 'CAP-6'
frozen: false
---

# Story 3: Gateway Android `TextToSpeech` e `SpeechRecognizer` in-app

## Intent

Fornire i gateway Android 100% nativi (€0, senza permessi di rete) per la sintesi vocale in italiano (`TextToSpeechGateway` / `AndroidTextToSpeechGateway`) e per il riconoscimento vocale conversazionale in-app (`ConversationalVoiceGateway` / `InAppSpeechRecognizerGateway`), con mutua esclusione anti-eco TTS/STT, parziali in tempo reale, gestione focus audio e fallback automatico a `AndroidVoiceRecognitionGateway` (`RecognizerIntent`).

## Scope

- **Incluso:**
  - `domain/voice/TextToSpeechGateway.kt` e `domain/voice/ConversationalVoiceGateway.kt`: interfacce dominio pure (stati immutabili `TextToSpeechState`, parziali live, `lastRecognitionResult`, `DEFAULT_ANTI_ECHO_DELAY_MS = 180L`).
  - `data/voice/AndroidTextToSpeechGateway.kt`: inizializzazione lazy/sicura in `it-IT`, attesa deterministica del completamento tramite `UtteranceProgressListener`, audio focus transitorio (`AudioFocusRequest` >= API 26, fallback API 24-25), gestione `setMuted`, `stop`, `shutdown` e timeout di sicurezza.
  - `data/voice/InAppSpeechRecognizerGateway.kt`: wrapper testabile `SpeechRecognizerHandle`, esecuzione sul main thread, estrazione risultati parziali/finali e livello RMS, mapping `ERROR_NO_MATCH`/`ERROR_SPEECH_TIMEOUT -> NoSpeech`, `RECORD_AUDIO` permission guard, buffer anti-eco configurabile (`180 ms`), fallback automatico su `AndroidVoiceRecognitionGateway` quando `SpeechRecognizer.isRecognitionAvailable(context) == false`.
  - `AndroidManifest.xml`: blocco `<queries>` per `android.speech.RecognitionService` e `android.intent.action.TTS_SERVICE` senza aggiungere alcun nuovo permesso.
  - Binding in `DomainModule.kt` preservando `KoinGatewayBindTest` (`AndroidVoiceRecognitionGateway` <-> `VoiceRecognitionGateway`).
  - Test Robolectric per TTS gateway, in-app STT gateway (parziali, RMS, errori, retry/silence, fallback), `KoinModuleTest` e `VoicePrivacyAuditTest`.
- **Escluso:**
  - UI Compose `VoiceAssistantSheet` e `VoiceAssistantViewModel` (Story 4).
  - Test E2E completi e rimozione vecchi sheet (Story 5).

## Code Map

- `app/src/main/java/it/togo/app/domain/voice/TextToSpeechGateway.kt` -- contratto dominio sintesi vocale.
- `app/src/main/java/it/togo/app/domain/voice/ConversationalVoiceGateway.kt` -- estensione conversazionale di `VoiceRecognitionGateway`.
- `app/src/main/java/it/togo/app/data/voice/AndroidTextToSpeechGateway.kt` -- implementazione Android `TextToSpeech` `it-IT`.
- `app/src/main/java/it/togo/app/data/voice/InAppSpeechRecognizerGateway.kt` -- implementazione `SpeechRecognizer` in-app con fallback a `RecognizerIntent`.
- `app/src/main/AndroidManifest.xml` -- `<queries>` visibility Android 11+ senza nuovi permessi.
- `app/src/main/java/it/togo/app/di/DomainModule.kt` -- binding `TextToSpeechGateway` e `ConversationalVoiceGateway`.
- `app/src/test/java/it/togo/app/data/voice/AndroidTextToSpeechGatewayTest.kt` e `InAppSpeechRecognizerGatewayTest.kt` -- test unitari Robolectric SDK 34.

## Tasks & Acceptance

**Execution:**
- [x] `app/src/main/java/it/togo/app/domain/voice/TextToSpeechGateway.kt` -- definire contratto dominio e `TextToSpeechState`.
- [x] `app/src/main/java/it/togo/app/domain/voice/ConversationalVoiceGateway.kt` -- estendere `VoiceRecognitionGateway` con parziali, RMS, esito strutturato e anti-eco.
- [x] `app/src/main/java/it/togo/app/data/voice/AndroidTextToSpeechGateway.kt` -- implementare sintesi vocale `it-IT`, `UtteranceProgressListener`, mute, audio focus e shutdown sicuro.
- [x] `app/src/main/java/it/togo/app/data/voice/InAppSpeechRecognizerGateway.kt` -- implementare `SpeechRecognizer` in-app con parziali, anti-eco e fallback automatico a `AndroidVoiceRecognitionGateway`.
- [x] `app/src/main/AndroidManifest.xml` e `app/src/main/java/it/togo/app/di/DomainModule.kt` -- aggiungere `<queries>` e binding Koin.
- [x] `app/src/test/java/it/togo/app/data/voice/AndroidTextToSpeechGatewayTest.kt`, `InAppSpeechRecognizerGatewayTest.kt`, `KoinModuleTest.kt` -- verificare comportamento gateway, fallback, privacy audit e Koin.

**Acceptance Criteria:**
- Given `AndroidTextToSpeechGateway` con `isMuted = false`, when `speak("Aggiunto.")` viene invocato, then l'utterance riproduce il testo e la coroutine sospende fino a `onDone` rilasciando l'audio focus; se `isMuted = true`, ritorna subito senza audio.
- Given `InAppSpeechRecognizerGateway` con `SpeechRecognizer` disponibile e permesso concesso, when arrivano `onPartialResults`, `onRmsChanged` e `onResults`, then `partialText`, `rmsLevel`, `state` e `lastRecognitionResult` si aggiornano rispettando il buffer anti-eco.
- Given dispositivo senza servizio `SpeechRecognizer`, when `startListening()` viene chiamato, then `isUsingFallback` diventa true e la richiesta viene inoltrata a `AndroidVoiceRecognitionGateway`.
- Given `VoicePrivacyAuditTest`, then tutti gli audit statici su manifest (solo `VIBRATE` + `RECORD_AUDIO`), rete e API file/log restano 100% verdi.

## Implementation Notes
- Introdotte le astrazioni testabili `NativeTtsHandle` e `SpeechRecognizerHandle` per coprire su Robolectric anche i listener Android nativi (`UtteranceProgressListener` e `RecognitionListener`), `AudioFocusRequest` (API >= 26 con fallback legacy API 24-25) e lo shutdown/ricreazione pulita tra sessioni.
- Conservato il binding singleton `AndroidVoiceRecognitionGateway -> VoiceRecognitionGateway` in `DomainModule` e introdotta l'estensione `ConversationalVoiceGateway -> InAppSpeechRecognizerGateway` con fallback automatico su `AndroidVoiceRecognitionGateway`.
- Aggiornato `AndroidManifest.xml` con i soli tag `<queries>` per visibility Android 11+ (`RecognitionService` e `TTS_SERVICE`), mantenendo zero permessi di rete.

## Spec Change Log
- Nessuna deviazione rispetto a `SPEC.md` (`CAP-1`, `CAP-2`, `CAP-3`, `CAP-6`).

## Review Triage Log
- Verificato il riutilizzo sicuro dopo `shutdown()` TTS / `destroy()` STT: entrambi i gateway reinizializzano i rispettivi handle nativi alla sessione successiva senza leak o eccezioni `SpeechRecognizer` off-main-thread.

## Verification

**Commands:**
- `ANDROID_HOME=/opt/android-sdk ./gradlew :app:testDebugUnitTest --init-script /home/antigravity/.gradle/init.d/maven-mirror.gradle --console=plain -Dorg.gradle.jvmargs="-Xmx2g -Dfile.encoding=UTF-8" --tests "it.togo.app.data.voice.*" --tests "it.togo.app.privacy.VoicePrivacyAuditTest" --tests "it.togo.app.di.KoinModuleTest" --tests "it.togo.app.KoinGatewayBindTest" --tests "it.togo.app.VoiceLauncherRegistrationTest"` -- `BUILD SUCCESSFUL` (`37` tests totali across 7 suite, `0` failures, `0` errors, `0` skipped).

