# Macchina a stati vocale per prodotti non in catalogo

Companion canonico di `SPEC.md` (`SPEC-categorizzazione-intelligente`). Estende la macchina a stati di `VoiceDialogEngine` (definita originariamente in `spec-assistente-vocale/state-machines.md`) sostituendo l'handoff manuale automatico a 0 match con il dialogo hands-free `CategorizingNewProduct`.

## Diagramma delle transizioni (delta su `VoiceDialogEngine`)

```mermaid
stateDiagram-v2
    ListeningInitial --> ResolvingProduct: Trascrizione valida
    ResolvingProduct --> Disambiguating: >1 match in catalogo
    ResolvingProduct --> NextMissingSlot: 1 match univoco
    ResolvingProduct --> CategorizingNewProduct: 0 match in catalogo

    Disambiguating --> NextMissingSlot: Candidato scelto (voce o tap)
    Disambiguating --> CategorizingNewProduct: Comando "nuovo" o tap "Nuovo prodotto"

    state CategorizingNewProduct {
        [*] --> ProposingCategory: confidenza HIGH o MEDIUM
        [*] --> AskingHint: confidenza LOW (nessun candidato forte)

        ProposingCategory --> ProposingCategory: "altra" / "prossima" (passa a candidato successivo)
        ProposingCategory --> ProposingCategory: indizio reparto o "simile a X" (ricalcola proposte)
        AskingHint --> ProposingCategory: indizio reparto o "simile a X" risolto
        AskingHint --> AskingHint: indizio non chiaro (retry <= 2)
        ProposingCategory --> AskingHint: esaurite le alternative (chiede indizio o da classificare)
    }

    CategorizingNewProduct --> CreatingCatalogProduct: "si" / tap Conferma proposta / "da classificare"
    CategorizingNewProduct --> HandoffManualNewProduct: "a mano" / tap "Inserisci a mano"
    CategorizingNewProduct --> RetryPaused: Retry esauriti (> 2)
    CategorizingNewProduct --> Cancelled: "annulla" / tap Annulla

    CreatingCatalogProduct --> NextMissingSlot: Prodotto salvato in CANONICAL_PRODUCT -> prosegue flusso vocale
    CreatingCatalogProduct --> HandoffManualNewProduct: Errore persistenza (fallback sicuro)

    HandoffManualNewProduct --> Closed: Annuncio TTS -> apre NewProductForm pre-compilato (nome + eventuale proposta)
```

## Nuovo stato in `VoiceDialogStep`

```kotlin
data class CategorizingNewProduct(
    val productName: String,
    val suggestions: List<CategorySuggestion>,
    val currentIndex: Int = 0,          // indice del candidato attualmente proposto
    val awaitingHint: Boolean = false,  // true quando confidenza LOW o alternative esaurite
) : VoiceDialogStep {
    val activeSuggestion: CategorySuggestion?
        get() = if (awaitingHint) null else suggestions.getOrNull(currentIndex)
}
```

> Nota su `HandoffManualNewProduct`: arricchire opzionalmente lo stato con `suggestedLevel3Id: Long? = null` così, se l'utente dice `"a mano"` o tocca `"Inserisci a mano"` durante `CategorizingNewProduct`, `NewProductForm` eredita anche la proposta già calcolata.

## Vocabolario deterministico italiano per `CategorizingNewProduct`

Normalizzazione coerente con `VoiceTurnParser` (lowercase, rimozione punteggiatura, accent-folding sicuro).

| Intento (`NewProductCategoryTurnResult`) | Espressioni riconosciute | Note |
|---|---|---|
| **Conferma proposta (`AcceptSuggestion`)** | `sì`, `si`, `confermo`, `ok`, `okay`, `va bene`, `esatto`, `certo`, `perfetto`, `aggiungi`, `crea`, `procedi` | Valido solo quando `activeSuggestion != null` |
| **Prossima alternativa (`NextSuggestion`)** | `altra`, `altro`, `prossima`, `successiva`, `cambia`, `no`, `non è questa`, `no altra` | Se esiste `currentIndex + 1` avanza; altrimenti imposta `awaitingHint = true` e chiede un reparto o un prodotto simile |
| **Parcheggio (`ParkUnclassified`)** | `da classificare`, `classifica dopo`, `non so`, `non lo so`, `salta`, `metti in altro`, `altri acquisti`, `non alimentare`, `non alimentari` | `isFood = false` solo se contiene `non alimentar*`; altrimenti `isFood = true` (`Alimentari da classificare`) |
| **Ereditarietà (`SimilarTo(reference)`)** | `simile a <X>`, `simile al/alla/ai/alle/agli <X>`, `come <X>`, `come il/la/i/le/gli <X>`, `stessa categoria di <X>` | Estrae `<X>`, cerca in catalogo, ricalcola proposta con `L1/L2/L3` del prodotto `<X>` e chiede conferma |
| **Indizio reparto/categoria (`CategoryHint(text)`)** | Qualsiasi altra frase ripulita da prefissi (`no`, `in`, `nel`, `nella`, `reparto`, `categoria`, `mettilo in`, `va in`), es. `"no, surgelati"`, `"formaggi"`, `"dispensa"`, `"pulizia casa"` | Ricalcola `CategorySuggestionEngine.suggest(productName, hint = text)` e propone il nuovo Top-1 |
| **Apri manuale (`OpenManual`)** | `a mano`, `manuale`, `scrivo io`, `inserisci a mano`, `apri scheda` | Passa a `HandoffManualNewProduct` |
| **Ripeti (`RepeatPrompt`)** | `ripeti`, `non ho sentito`, `come` | Ripete il prompt corrente |
| **Annulla (`Cancel`)** | `annulla`, `esci`, `chiudi`, `fermati`, `stop`, `lascia stare` | Chiude la sessione senza creare alcun prodotto in catalogo |

## Template TTS (lingua `it-IT`)

Formule brevi per non affaticare l'ascolto (si pronunciano `L1` e `L3`, omettendo `L2` se ridondante o pronunciando `L2` solo quando chiarisce):

- **Prima proposta (`HIGH` / `MEDIUM`)**:
  - `"Non ho <Prodotto> in catalogo. Lo aggiungo in <L1>, <L3>?"`
  - *(Se proveniente da `Disambiguating` + `"nuovo"`)*: `"Ok, creo <Prodotto>. Lo aggiungo in <L1>, <L3>?"`
- **Proposta successiva (`NextSuggestion`)**:
  - `"Allora in <L1>, <L3>?"`
- **Proposta ricalcolata da indizio o `"simile a"`**:
  - `"Ho trovato <L1>, <L3>. Va bene?"`
- **Nessun candidato forte (`awaitingHint == true`, prima volta)**:
  - `"Non ho <Prodotto> in catalogo. Dimmi un prodotto simile o il reparto, oppure dì da classificare o a mano."`
- **Alternative esaurite (`awaitingHint == true`, dopo `"altra"`)**:
  - `"Dimmi il reparto o un prodotto simile, oppure dì da classificare o a mano."`
- **Retry (1..2) in `ProposingCategory`**:
  - `"Non ho capito. Dì sì per confermare <L3>, altra, il reparto giusto, da classificare o a mano."`
- **Retry (1..2) in `AskingHint`**:
  - `"Non ho trovato una categoria per questo indizio. Dimmi un altro reparto o un prodotto simile, oppure dì da classificare o a mano."`
- **Dopo conferma e creazione in catalogo**:
  - Nessun annuncio ridondante separato se segue subito una domanda (es. `"Perfetto. Quanta quantità di <Prodotto>?"` oppure direttamente lo step successivo di `initializeProductDraft`). Se quantità e attributi erano già tutti nella prima frase, passa direttamente a `ConfirmingSummary`: `"Creato in <L3>. Confermi di aggiungere <riepilogo>?"`.

## Controlli touch in `VoiceAssistantSheet` per `CategorizingNewProduct`

Quando lo stato è `CategorizingNewProduct`, il pannello vocale mostra:
- **Card proposta attiva** (se `activeSuggestion != null`): nome prodotto nuovo + percorso `L1 › L2 › L3` + prodotti di esempio + pulsante primario **"Conferma categoria"**.
- **Chip alternative rapide**: le altre candidate (`Top-2`, `Top-3`) selezionabili con 1 tap (crea e prosegue subito).
- **Azioni secondarie**: chip **"Da classificare"** (alimentare / non alimentare) e pulsante già presente **"Inserisci a mano"** (handoff a `NewProductForm` pre-compilato).
- Nessun `TextField` obbligatorio nel foglio vocale: se l'utente vuole digitare una ricerca manuale, tocca `"Inserisci a mano"`.
