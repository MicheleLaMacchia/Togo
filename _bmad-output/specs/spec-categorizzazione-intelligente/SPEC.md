---
id: SPEC-categorizzazione-intelligente
companions:
  - classification-rules.md
  - state-machines.md
  - brownfield.md
sources: []
---

> **Canonical contract.** This SPEC and the files in `companions:` are the complete, preservation-validated contract for what to build, test, and validate. Source documents listed in frontmatter are for traceability — consult them only if you need narrative rationale or prose color this contract intentionally omits.

# Categorizzazione intelligente e leggera dei prodotti

## Why

Quando l'utente inserisce un prodotto assente dal catalogo di Togo (es. `"fagiolini"`), l'app impone oggi la selezione manuale top-down di 3 dropdown `readOnly` su una tassonomia di 22 Livelli 1, 100 Livelli 2 e 455 Livelli 3 — senza suggerimenti, senza ricerca di prodotti simili e senza possibilità di parcheggio rapido. Sulla voce il blocco è ancora più brusco: a 0 match l'assistente interrompe il dialogo mani libere e apre il form manuale vuoto. Inoltre, un prodotto salvato con categoria errata non è correggibile direttamente dalla lista attiva, ma costringe a passare dalle Impostazioni. L'obiettivo è rendere la classificazione dei nuovi prodotti rapida, precisa e reversibile sia nel flusso manuale sia in quello vocale, restando 100% offline.

## Capabilities

- **CAP-1**
  - **intent:** Il sistema propone automaticamente la tripletta di categoria (`L1 › L2 › L3`) più pertinente per un nome prodotto non presente in catalogo, 100% offline, mostrando prodotti di esempio della categoria suggerita.
  - **success:** Dato un nome prodotto (es. `"fagiolini"`, `"fagiolini surgelati"`, `"burrata"`, `"pesto di pistacchio"`), il motore locale restituisce fino a 3 candidati ordinati con livello di confidenza (`HIGH`, `MEDIUM`, `LOW`) e fino a 3 prodotti di esempio già presenti in quell'L3. Modificatori di contesto (`surgelato`, `fresco`, `in scatola`, `secco`, ecc.) spostano correttamente il candidato principale sul ramo merceologico coerente (es. `"fagiolini"` → `Ortofrutta › Ortaggi freschi › Legumi freschi`; `"fagiolini surgelati"` → `Surgelati › Frutta e verdura surgelate › Verdure e legumi`).
- **CAP-2**
  - **intent:** L'utente può ereditare l'intera tripletta `L1 › L2 › L3` da un prodotto già presente nel catalogo ("Simile a…") oppure parcheggiare temporaneamente il prodotto senza bloccarsi ("Classifica dopo").
  - **success:** Cercando un prodotto noto (es. `"Piselli freschi"`), un solo tap popola contemporaneamente `L1`, `L2` e `L3` con quelli del prodotto scelto. Scegliendo "Classifica dopo" l'utente assegna in 1 tap `Alimentari da classificare` o `Non alimentari da classificare` (già presenti sotto `Altri acquisti › Beni da classificare`) e prosegue l'inserimento.
- **CAP-3**
  - **intent:** Nel flusso manuale di creazione nuovo prodotto (`NewProductForm`), l'utente vede una vista compatta con categoria già pre-selezionata e può confermare in 1 tap o rifinire la scelta senza attrito.
  - **success:** Con confidenza `HIGH` o `MEDIUM`, `NewProductForm` pre-popola `L1/L2/L3` e mostra una card compatta (`L1 › L2 › L3` + prodotti di esempio) con fino a 2 chip di alternative rapide, il campo `"Simile a…"` e una sezione collassata `"Modifica categoria"` che espande i 3 dropdown `L1/L2/L3` già valorizzati, la proposta di nuovo L3 e l'azione `"Classifica dopo"`. Con confidenza `LOW` il form evidenzia subito `"Simile a…"`, `"Classifica dopo"` e i selettori manuali. Il pulsante `"Crea prodotto"` è abilitato subito quando la proposta è pre-selezionata.
- **CAP-4**
  - **intent:** Nel flusso vocale, l'utente può categorizzare un prodotto assente dal catalogo restando interamente a voce e aprire il form manuale solo su richiesta esplicita o interazione touch.
  - **success:** A 0 match nel catalogo (o su comando `"nuovo"` in disambiguazione), `VoiceDialogEngine` entra nello step `CategorizingNewProduct` invece di forzare l'handoff manuale. Con proposta `HIGH`/`MEDIUM`, il TTS chiede conferma della categoria proposta; l'utente può rispondere `"sì"`, `"altra"` (cicla Top-2/Top-3), fornire un indizio di reparto o prodotto simile (es. `"no, surgelati"`, `"simile ai piselli"`), dire `"da classificare"` oppure `"a mano"`. Con confidenza `LOW`, il TTS chiede un reparto o un prodotto simile (o `"da classificare"` / `"a mano"`). L'handoff a `NewProductForm` (pre-compilato con nome e proposta corrente) avviene solo su comando `"a mano"` o tap sul controllo manuale.
- **CAP-5**
  - **intent:** Quando l'utente conferma la categoria di un nuovo prodotto nel flusso vocale, il prodotto viene salvato immediatamente nel catalogo e la sessione vocale prosegue normalmente su quantità, attributi e conferma finale.
  - **success:** Confermata la categoria in `CategorizingNewProduct`, il prodotto viene persistito in `CANONICAL_PRODUCT` (`is_user_defined = 1` + sinonimo accent-fold tramite `CreateCanonicalProductUseCase`) e selezionato nella sessione corrente; il dialogo prosegue su quantità/unità compatibili, attributi pertinenti al nuovo L3 e conferma finale/duplicati. In una sessione successiva (vocale o manuale), lo stesso prodotto viene riconosciuto direttamente dal catalogo.
- **CAP-6**
  - **intent:** Modificando dalla lista attiva una voce di un prodotto creato dall'utente (`isUserDefined = true`), l'utente può correggerne rapidamente la categoria in-place aggiornando direttamente il catalogo.
  - **success:** In modalità modifica (`AddItemBottomSheet`), per i prodotti `isUserDefined = true` la categoria attuale è visibile fin dallo step iniziale con un'azione diretta `"Cambia categoria"` che usa il selettore compatto (proposte / `"Simile a…"` / dropdown pre-compilati / `"Classifica dopo"`). Confermando il cambio, il sistema aggiorna direttamente il record in `CANONICAL_PRODUCT` (`updateUserProduct`) e l'eventuale override sulla voce, spostando subito la voce nella sezione corretta della lista attiva senza dover passare da *Impostazioni → I miei prodotti*.

## Constraints

- **100% offline e zero permesso `INTERNET`**: nessuna chiamata di rete, nessuna API AI/LLM esterna, nessuna modifica ai permessi in `AndroidManifest.xml` (restano solo `VIBRATE` e `RECORD_AUDIO`). Nessun modello ML pesante in bundle nell'APK.
- **Retrocompatibilità completa del modello dati**: la tassonomia resta a 3 livelli (`TAXONOMY_LEVEL_1`, `TAXONOMY_LEVEL_2`, `TAXONOMY_LEVEL_3`); ogni prodotto canonico continua ad avere un `level3Id` valido. Nessuna migrazione distruttiva del database Room; export/condivisione (`ShareListUseCase`), import (`ImportShoppingListUseCase`), storico e regole apprese restano compatibili al 100%.
- **Nessuna creazione silenziosa**: sia in manuale sia in vocale, nessun prodotto viene creato in `CANONICAL_PRODUCT` senza conferma esplicita dell'utente sulla categoria proposta o scelta (anche in caso di errori audio o retry esauriti nel vocale).
- **Esclusione reciproca TTS/STT e resilienza vocale**: il nuovo step `CategorizingNewProduct` rispetta mutua esclusione TTS/STT con buffer anti-eco, massimo 2 retry prima di `RetryPaused` e controlli touch equivalenti su `VoiceAssistantSheet`.
- **Dominio puro e testabile**: `CategorySuggestionEngine`, il lessico semantico, l'estensione di `VoiceDialogEngine`/`VoiceTurnParser`/`VoicePromptBuilder` vivono nel layer `domain/` senza dipendenze Android, coperti da test unitari JVM.
- **Integrità DI, Design System e accessibilità**: ogni nuovo servizio/use case è registrato in Koin (`KoinModuleTest` verde); tutti i nuovi componenti Compose usano esclusivamente token `TogoTheme` (`DarkModeTokenUsageTest` verde), touch target ≥ 48dp e semantica TalkBack (`dialogAccessibilityModifier`, `contentDescription`).
- **Distinzione prodotti di sistema vs user-defined**: la modifica in-place della categoria aggiorna `CANONICAL_PRODUCT` solo per prodotti `isUserDefined = true`; per i prodotti preinstallati resta invariato il meccanismo esistente di correzione con `LearnedRule`.

## Non-goals

- Integrazione di modelli AI/LLM remoti o on-device (Gemini Nano, API cloud, download di modelli).
- Eliminazione del Livello 3 dalla tassonomia, riduzione a 2 livelli o modifica dei 22 L1 / 100 L2 / 455 L3 preinstallati.
- Creazione vocale di nuove categorie L1, L2 o L3 (la proposta di un nuovo L3 resta disponibile solo in `NewProductForm` manuale, come da Story 7.2).
- Modifica del formato testuale di condivisione/importazione lista (`ShareListUseCase` / `ImportShoppingListUseCase`).
- Modifica o eliminazione di prodotti del catalogo preinstallato (`isUserDefined = false`).
- Nuove schermate dedicate di revisione batch dei prodotti "da classificare" (la revisione puntuale avviene già in lista attiva o in *Impostazioni → I miei prodotti*).

## Success signal

**Manuale:** l'utente cerca `"fagiolini"` nella pagina Spesa, tocca `"Crea nuovo prodotto"` e vede già pre-selezionata la card `Ortofrutta › Ortaggi freschi › Legumi freschi` (con esempi *"Fave fresche, Piselli freschi"*) e la chip alternativa `Surgelati › Verdure e legumi`; conferma con 1 solo tap senza aprire i 3 dropdown. Se si accorge di aver scelto la categoria sbagliata, tocca la voce nella lista attiva, usa `"Cambia categoria"` (o `"Simile a…"`), salva e vede il prodotto spostarsi subito nel reparto giusto senza aprire le Impostazioni.

**Vocale:** l'utente tocca il microfono e dice *"aggiungi mezzo chilo di fagiolini"*; l'app risponde *"Non ho Fagiolini in catalogo. Lo aggiungo in Ortofrutta, Legumi freschi?"*, l'utente dice *"sì"*, l'app crea il prodotto in catalogo e chiede conferma della voce (*"Confermi di aggiungere Fagiolini, 500 grammi?"*), salva con *"sì"* e dal giro successivo riconosce `"fagiolini"` direttamente dal catalogo senza più chiedere la categoria.

## Assumptions

- Anche il comando `"nuovo"` pronunciato nello step `Disambiguating` (es. l'utente rifiuta i candidati proposti) entra nello step vocale `CategorizingNewProduct` anziché forzare subito l'handoff manuale.
- Nel flusso vocale, il comando `"da classificare"` assegna `Alimentari da classificare` per default e `Non alimentari da classificare` se l'utente pronuncia esplicitamente `"non alimentare"` / `"non alimentari"`.
- Con confidenza `LOW`, il flusso vocale non propone un L3 poco affidabile ma chiede un indizio (reparto o prodotto simile), `"da classificare"` o `"a mano"`; il form manuale apre direttamente i controlli di selezione mettendo in evidenza `"Simile a…"` e `"Classifica dopo"`.
- Il lessico semantico offline può essere ospitato in Kotlin puro nel layer `domain/` (struttura dati compilata, zero I/O e zero dipendenze Android) oppure in asset caricato tramite interfaccia di dominio, purché deterministico e testabile su JVM.

## Open Questions

Nessuna.
