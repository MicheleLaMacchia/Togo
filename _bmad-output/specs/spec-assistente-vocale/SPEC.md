---
id: SPEC-assistente-vocale
companions:
  - state-machines.md
  - brownfield.md
sources: []
---

> **Canonical contract.** This SPEC and the files in `companions:` are the complete, preservation-validated contract for what to build, test, and validate. Source documents listed in frontmatter are for traceability — consult them only if you need narrative rationale or prose color this contract intentionally omits.

# Assistente vocale conversazionale

## Why

L'inserimento vocale attuale è una dettatura one-shot con popup esterno e doppio passaggio di conferma manuale che costringe l'utente a digitare o compilare il form ogni volta che mancano quantità, unità o attributi, e fallisce sugli articoli determinativi italiani (es. "aggiungi la pizza"). L'utente vuole interagire a voce con l'app senza toccare lo schermo per aggiungere un prodotto già categorizzato, venendo guidato sui soli dettagli facoltativi mancanti fino a una conferma parlata finale, e passando automaticamente all'inserimento manuale solo quando il prodotto non è ancora nel catalogo — il tutto senza servizi AI a pagamento e nel rispetto del vincolo local-first di Togo.

## Capabilities

- **CAP-1**
  - **intent:** L'utente può avviare un dialogo vocale bidirezionale in-app sulla pagina Spesa e nominare un prodotto con frasi naturali in italiano (inclusi verbi d'azione e articoli determinativi).
  - **success:** Al tap sul pulsante microfono l'app ascolta in-app e trascrive la frase in italiano. Espressioni come "aggiungi la pizza" o "metti due confezioni di pizza surgelata Buitoni" rimuovono verbi e articoli ed estraggono nome prodotto ed eventuali quantità, unità, marca, variante e conservazione già presenti.
- **CAP-2**
  - **intent:** Il sistema risolve il prodotto pronunciato sul catalogo e guida l'utente nei tre casi: match univoco, più candidati, oppure prodotto non categorizzato.
  - **success:** Con 1 candidato il dialogo passa direttamente ai campi mancanti. Con più candidati l'app legge a voce le prime opzioni e le mostra a schermo; l'utente può scegliere a voce (ordinale o parola chiave), toccare una chip o dire "nuovo". Con 0 candidati (o comando "nuovo") l'app annuncia a voce che il prodotto non è nel catalogo, chiude l'interazione vocale e apre `AddItemBottomSheet` direttamente su `NewProductForm` precompilato con il nome del prodotto (e gli eventuali campi già estratti).
- **CAP-3**
  - **intent:** L'utente può fornire o saltare vocalmente i soli dettagli facoltativi mancanti e pertinenti al prodotto (quantità/unità, marca, variante, conservazione).
  - **success:** I campi già riconosciuti nella prima frase non vengono richiesti di nuovo. Gli attributi richiesti seguono la pertinenza del Livello 3 del prodotto. A ogni turno "salta/no/nessuna/niente" salta il singolo campo (lasciandolo vuoto, inclusa quantità 0.0) e "basta/fatto" salta i restanti campi facoltativi andando direttamente allo step finale.
- **CAP-4**
  - **intent:** L'utente può indicare una quantità senza specificare l'unità di misura e ricevere comunque un'unità di conteggio coerente valida su tutto il catalogo.
  - **success:** `StandardUnit.PIECE` è supportata per tutti i prodotti del catalogo; nel parser vocale "unità", "pezzo", "pezzi" e "pz" mappano su `StandardUnit.PIECE`. Se l'utente dice solo un numero senza unità, il dialogo vocale applica `StandardUnit.PIECE` e lo pronuncia come "pezzo"/"pezzi". Se l'utente specifica un'unità esplicita compatibile, questa prevale.
- **CAP-5**
  - **intent:** Prima di scrivere in lista un nuovo prodotto non duplicato, l'utente riceve un riepilogo vocale unico e decide se confermare o annullare.
  - **success:** L'app pronuncia "Confermi di aggiungere <Prodotto>[, <quantità unità>][, <marca>][, <variante>][, <conservazione>]?" includendo solo i campi valorizzati. Su risposta affermativa ("sì", "confermo", "ok", "va bene", "aggiungi") salva la voce in lista, pronuncia "Aggiunto" e chiude il dialogo. Su risposta negativa ("no", "annulla") chiude immediatamente senza salvare nulla.
- **CAP-6**
  - **intent:** Se il prodotto è già presente nella lista attiva, l'utente risolve il duplicato interamente a voce nello step finale senza un turno separato di conferma.
  - **success:** Quando esiste una voce attiva non spuntata con lo stesso `productId`, lo step finale segnala la voce esistente e chiede vocalmente come procedere: con quantità valorizzate e unità compatibili offre Somma, Sostituisci, Aggiungi a parte o Annulla; con unità incompatibili o quantità assente omette Somma e offre Sostituisci, Aggiungi a parte o Annulla. Somma converte e aggrega le quantità compatibili, Sostituisci aggiorna la voce, Aggiungi a parte crea una voce distinta, Annulla non modifica nulla; dopo il salvataggio pronuncia "Aggiornato" (Somma/Sostituisci) o "Aggiunto" (Aggiungi a parte) e chiude.
- **CAP-7**
  - **intent:** L'utente interagisce tramite un unico pannello conversazionale che unifica stato vocale, anteprima live e controlli touch di emergenza.
  - **success:** I due fogli sequenziali `VoiceBottomSheet` e `VoiceConfirmationSheet` sono sostituiti da un unico pannello conversazionale che mostra domanda corrente, trascrizione parziale, campi raccolti in tempo reale e pulsanti touch sempre utilizzabili (Muto TTS, Salta, Conferma, Annulla, Inserisci a mano, scelte di disambiguazione/duplicato). Errori audio o silenzio ripetuto non bloccano l'utente e non salvano mai senza conferma esplicita.

## Constraints

- **Costo operativo zero**: nessuna API cloud a pagamento, nessuna API key nel codice o nell'APK, nessun modello LLM remoto o bundle locale pesante. Tutto usa esclusivamente API Android native (`TextToSpeech`, `SpeechRecognizer` con fallback `RecognizerIntent`).
- **Privacy e zero permesso `INTERNET`**: `AndroidManifest.xml` mantiene solo `VIBRATE` e `RECORD_AUDIO`; l'app non apre connessioni di rete, non salva file audio e non registra in log il testo pronunciato.
- **Esclusione reciproca TTS/STT**: il microfono non viene mai avviato mentre il TTS sta parlando; l'ascolto parte solo dopo completamento del TTS più un cuscinetto anti-eco (`~150-200 ms`).
- **Fallback degradato garantito**: se `SpeechRecognizer` in-app non è disponibile sul dispositivo, l'app ripiega automaticamente su `RecognizerIntent`; se il TTS è muto o non disponibile, il dialogo prosegue normalmente mostrando le domande a schermo.
- **Sessione a singolo prodotto sulla sola pagina Spesa**: il dialogo gestisce un prodotto per volta e termina subito dopo il salvataggio o l'annullamento. Il vocale resta disponibile solo su Spesa e non crea azioni "Da fare".
- **Compatibilità del flusso manuale e dei dati esistenti**: in `ProductUnitResolver` `StandardUnit.PIECE` viene aggiunta in coda ai gruppi che non la contengono (preservando il default merceologico nel form manuale, salvo categorie naturalmente a confezioni/pezzi come `Pizze e focacce`). Il salvataggio vocale preserva `productName`, applica eventuali `LearnedRule` tramite `AssignCanonicalCategoryUseCase` e registra nuove marche/varianti in `UserAttributeRepository`.
- **Coerenza unità parlate e scritte**: il mapping delle unità tra `VoiceCommandParser` e `StandardUnit.italianName` deve essere univoco e coerente (risolvendo l'attuale disallineamento `vasetto` → `POT`/`pentola` vs `JAR`/`vasetto`).
- **Dominio puro e testabile**: macchina a stati conversazionale, parser esteso, generatore frasi TTS e use case di risoluzione duplicati vivono nel layer `domain/` senza dipendenze Android, verificabili con test JVM e Robolectric.
- **Design system e accessibilità**: il pannello conversazionale usa esclusivamente token `TogoTheme` (compatibile con `DarkModeTokenUsageTest`), `dialogAccessibilityModifier` e descrizioni accessibili TalkBack.

## Non-goals

- Integrazione di modelli AI/LLM (cloud, Gemini Nano o modelli locali), backend proxy o gestione API key.
- Loop continuo multi-prodotto ("Vuoi aggiungere altro?") o riconoscimento di più prodotti distinti nella stessa frase vocale.
- Aggiunta, modifica o spunta vocale di azioni della pagina "Da fare".
- Creazione vocale di nuovi prodotti o categorie L1/L2/L3 (i prodotti non categorizzati passano sempre al form manuale `NewProductForm`).
- Modifica vocale mirata di singoli campi dopo un "no" alla conferma finale (su "no" la sessione annulla e chiude).
- Introduzione di un nuovo valore enum `StandardUnit.UNIT` o migrazioni database aggiuntive.

## Success signal

Sulla pagina Spesa, l'utente tocca il microfono e dice "aggiungi la pizza": l'app elenca a voce e a schermo i candidati del catalogo; dicendo "surgelata", poi "due", poi "Buitoni", sente "Confermi di aggiungere Pizza Surgelata, 2 pezzi, Buitoni?", risponde "sì", sente "Aggiunto" e ritrova la voce in lista senza aver digitato nulla. Ripetendo "aggiungi pizza surgelata" con la voce già attiva, l'app propone nello step finale di sommare, sostituire, aggiungere a parte o annullare e completa l'operazione a voce. Dicendo un prodotto assente dal catalogo (es. "aggiungi burrata al tartufo"), l'app avvisa vocalmente e apre direttamente `NewProductForm` precompilato con il nome pronunciato.

## Assumptions

- Su risoluzione duplicato con **Somma** o **Sostituisci** il feedback vocale conclusivo è `"Aggiornato"`, mentre con **Aggiungi a parte** è `"Aggiunto"`.
- In caso di silenzio o audio incomprensibile su un turno, l'assistente sollecita al massimo **2 volte** prima di mettersi in pausa sui controlli touch, senza mai salvare automaticamente.
- In fase di disambiguazione il TTS legge al massimo i primi **3** candidati, mentre lo schermo ne mostra fino a **5** più l'opzione `"Nuovo prodotto"`.

## Open Questions

Nessuna.
