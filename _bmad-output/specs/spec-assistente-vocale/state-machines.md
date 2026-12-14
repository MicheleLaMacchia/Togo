# Macchina a stati, vocabolario vocale e testi TTS

Companion canonico di `SPEC.md` (`SPEC-assistente-vocale`). Definisce transizioni, vocabolario deterministico di controllo, formule TTS e gestione errori del motore `VoiceDialogEngine`.

## Diagramma degli stati

```mermaid
stateDiagram-v2
    [*] --> ListeningProduct: Avvio microfono (permesso RECORD_AUDIO concesso)

    ListeningProduct --> ResolvingProduct: Trascrizione valida
    ListeningProduct --> ListeningProduct: Silenzio/errore (retry <= 2)
    ListeningProduct --> PausedManualFallback: Retry esauriti
    ListeningProduct --> Closed: Annulla / Back / Chiudi

    ResolvingProduct --> HandoffNewProduct: 0 match nel catalogo
    ResolvingProduct --> DisambiguateProduct: >1 match nel catalogo
    ResolvingProduct --> NextMissingSlot: 1 match univoco

    DisambiguateProduct --> NextMissingSlot: Candidato scelto (voce o tap)
    DisambiguateProduct --> HandoffNewProduct: Comando "nuovo" o tap "Nuovo prodotto"
    DisambiguateProduct --> DisambiguateProduct: Non riconosciuto (retry <= 2)
    DisambiguateProduct --> PausedManualFallback: Retry esauriti
    DisambiguateProduct --> Closed: Annulla

    HandoffNewProduct --> Closed: Annuncio TTS completato -> apre NewProductForm precompilato

    NextMissingSlot --> AskQuantityUnit: Quantita non ancora fornita
    NextMissingSlot --> AskBrand: Quantita gia nota o saltata, hasBrand && brand == null
    NextMissingSlot --> AskVariant: hasVariant && variant == null
    NextMissingSlot --> AskCondition: hasCondition && condition == null
    NextMissingSlot --> CheckDuplicate: Nessun altro campo da chiedere

    AskQuantityUnit --> NextMissingSlot: Quantita (+ unita o default PIECE) / "salta"
    AskQuantityUnit --> CheckDuplicate: "basta" / "fatto"
    AskQuantityUnit --> AskQuantityUnit: Unita incompatibile o silenzio (retry <= 2)
    AskQuantityUnit --> PausedManualFallback: Retry esauriti
    AskQuantityUnit --> Closed: Annulla

    AskBrand --> NextMissingSlot: Marca dettata / "salta"
    AskBrand --> CheckDuplicate: "basta" / "fatto"
    AskBrand --> PausedManualFallback: Retry esauriti
    AskBrand --> Closed: Annulla

    AskVariant --> NextMissingSlot: Variante dettata / "salta"
    AskVariant --> CheckDuplicate: "basta" / "fatto"
    AskVariant --> PausedManualFallback: Retry esauriti
    AskVariant --> Closed: Annulla

    AskCondition --> NextMissingSlot: Conservazione valida / "salta"
    AskCondition --> CheckDuplicate: "basta" / "fatto"
    AskCondition --> AskCondition: Valore fuori elenco (retry <= 2)
    AskCondition --> PausedManualFallback: Retry esauriti
    AskCondition --> Closed: Annulla

    CheckDuplicate --> ConfirmNewItem: Nessuna voce attiva con stesso productId
    CheckDuplicate --> ResolveDuplicate: Esiste voce attiva con stesso productId

    ConfirmNewItem --> SavingAndAnnouncing: "si" / tap Conferma
    ConfirmNewItem --> Closed: "no" / "annulla" / tap Annulla
    ConfirmNewItem --> ConfirmNewItem: Non chiaro (retry <= 2)
    ConfirmNewItem --> PausedManualFallback: Retry esauriti

    ResolveDuplicate --> SavingAndAnnouncing: Somma / Sostituisci / Aggiungi a parte (voce o tap)
    ResolveDuplicate --> Closed: "annulla" / "no"
    ResolveDuplicate --> ResolveDuplicate: Scelta non valida o silenzio (retry <= 2)
    ResolveDuplicate --> PausedManualFallback: Retry esauriti

    PausedManualFallback --> ListeningProduct: Tap "Parla" (riprende stato sospeso)
    PausedManualFallback --> HandoffNewProduct: Tap "Inserisci a mano"
    PausedManualFallback --> Closed: Tap "Annulla"

    SavingAndAnnouncing --> Closed: Salvataggio completato + TTS "Aggiunto" / "Aggiornato"
```

## Vocabolario deterministico di controllo (italiano)

Il confronto usa normalizzazione minuscola, rimozione punteggiatura finale e accent-folding dove sicuro (es. `"si"` / `"sì"`).

| Intento | Espressioni riconosciute | Stati validi |
|---|---|---|
| **Annulla sessione** | `annulla`, `esci`, `chiudi`, `fermati`, `stop`, `lascia stare` | Tutti gli stati di ascolto |
| **Ripeti domanda** | `ripeti`, `non ho sentito`, `come` | Tutti gli stati di domanda |
| **Salta singolo campo** | `salta`, `nessuna`, `nessuno`, `niente`, `no`, `avanti`, `non importa`, `senza` | `AskQuantityUnit`, `AskBrand`, `AskVariant`, `AskCondition` |
| **Salta tutto e vai a conferma** | `basta`, `basta così`, `fatto`, `fine`, `aggiungi`, `aggiungilo`, `aggiungila`, `così` | `AskQuantityUnit`, `AskBrand`, `AskVariant`, `AskCondition` |
| **Nuovo prodotto** | `nuovo`, `nuovo prodotto`, `crea`, `crea nuovo`, `nessuno di questi`, `altro` | `DisambiguateProduct` |
| **Selezione ordinale** | `primo`/`prima`/`uno`/`1`, `secondo`/`seconda`/`due`/`2`, `terzo`/`terza`/`tre`/`3`, `quarto`/`quarta`/`quattro`/`4`, `quinto`/`quinta`/`cinque`/`5` | `DisambiguateProduct` |
| **Conferma positiva** | `sì`, `si`, `confermo`, `ok`, `okay`, `va bene`, `esatto`, `certo`, `aggiungi`, `procedi` | `ConfirmNewItem` |
| **Conferma negativa** | `no`, `annulla`, `sbagliato`, `fermati`, `non confermo` | `ConfirmNewItem` |
| **Duplicato: Somma** | `somma`, `sommare`, `aggiungi`, `unisci`, `aumenta` (solo se `canSum == true`) | `ResolveDuplicate` |
| **Duplicato: Sostituisci** | `sostituisci`, `sostituire`, `cambia`, `aggiorna`, `rimpiazza` | `ResolveDuplicate` |
| **Duplicato: Aggiungi a parte** | `separa`, `a parte`, `aggiungi a parte`, `nuova voce`, `separata`, `entrambe`, `tieni entrambe` | `ResolveDuplicate` |
| **Duplicato: Annulla** | `annulla`, `no`, `lascia stare`, `niente` | `ResolveDuplicate` |

## Regole di parsing sui turni di slot

- **Turno 1 (`ListeningProduct`)**:
  - Rimuove verbi d'azione (`aggiungi`, `metti`, `compra`, `prendi`, `voglio`, `segna`, `inserisci`) e articoli/preposizioni (`il`, `lo`, `la`, `i`, `gli`, `le`, `l'`, `un'`, `d'`, `di`, `del`, `dello`, `della`, `dei`, `degli`, `delle`, `dell'`).
  - Riconosce numeri italiani in lettere (1..10, 12, 15, 20, 25, 30, 50, 100, 150, 200, 250, 300, 400, 500, 750, 1000, `mezzo`/`mezza`, forme composte `uno e mezzo` → `1.5`, `due e mezzo` → `2.5`, `un etto e mezzo` → `150 g`).
  - Mappa `"unità"`, `"pezzo"`, `"pezzi"`, `"pz"` → `StandardUnit.PIECE`.
  - Mappa `"vasetto"`, `"vasetti"`, `"barattolo"`, `"barattoli"` → `StandardUnit.JAR` (allineato a `StandardUnit.italianName`).
  - Estrae marche note confrontando la frase con `ProductAttribute.defaultBrands` + marche utente da `UserAttributeRepository`, conservazione da `ProductAttribute.conditionOptions`, e varianti da `VARIANT_PHRASES`.
- **Turno `AskQuantityUnit`**:
  - Numero + unità compatibile con `ProductUnitResolver.forProduct(product)` → imposta `quantity` e `unit`.
  - Solo numero senza unità → imposta `quantity` e `unit = StandardUnit.PIECE` (pronunciato `"pezzo"`/`"pezzi"`).
  - Unità incompatibile → mantiene lo stato e chiede un'unità tra quelle compatibili (contando come retry).
  - `"salta"` / `"no"` / `"niente"` → `quantity = 0.0`, `unit = defaultUnit` (`hasQuantity == false`), avanza al prossimo slot.
- **Turno `AskBrand` / `AskVariant`**:
  - Accetta il testo libero pulito da prefissi ridondanti (`"marca "`, `"della "`, `"variante "`), normalizzato con `ProductNameNormalizer.capitalizeFirstWord`.
- **Turno `AskCondition`**:
  - Accetta un valore presente in `ProductAttribute.conditionOptions` (match case-insensitive / accent-insensitive, es. `fresco`, `surgelato`, `sottovuoto`, `sottolio`, `affettato`, `macinato`, `grattugiato`, `pronto`). Valori fuori elenco richiedono ripetizione.

## Template TTS (lingua `it-IT`)

I testi vanno tenuti brevi, naturali e privi di abbreviazioni ambigue:

- **Avvio ascolto**: `"Dimmi il prodotto"` (opzionale/breve; in modalità muto solo etichetta a schermo).
- **Non trovato (0 match)**: `"Non ho trovato <nome> nel catalogo. Ti apro la schermata per aggiungerlo a mano."`
- **Disambiguazione (2–3+ match)**: `"Ho trovato <c1>, <c2>[ e <c3>]. Quale scegli, oppure dì nuovo?"` (se > 3 match aggiunge `"e altri risultati sullo schermo"`).
- **Quantità e unità**: `"Quanta ne vuoi? Puoi dire anche salta o basta."` (prima volta; sui prodotti maschili/generici forma neutra accettabile: `"Quanti ne vuoi?"` o `"Indica la quantità, oppure dì salta o basta."`).
- **Unità incompatibile**: `"Per <Prodotto> puoi usare <elenco unità in italiano>. Quanti ne vuoi?"`
- **Marca**: `"Vuoi indicare la marca? Altrimenti dì salta o basta."`
- **Variante**: `"Vuoi indicare una variante? Altrimenti dì salta o basta."`
- **Conservazione**: `"Come lo preferisci? Ad esempio fresco o surgelato. Altrimenti dì salta o basta."`
- **Conferma finale (non duplicato)**: `"Confermi di aggiungere <Prodotto>[, <quantità unità>][, <marca>][, <variante>][, <conservazione>]?"`
- **Step finale duplicato (`canSum == true`)**: `"<Prodotto> è già in lista[ con <q.tà esistente>][ (<marca esistente>)]. Vuoi sommare[ <q.tà nuova>], sostituire, aggiungere a parte o annullare?"`
- **Step finale duplicato (`canSum == false`)**: `"<Prodotto> è già in lista[ (<marca esistente>)]. Vuoi sostituire, aggiungere a parte o annullare?"`
- **Retry rumore/silenzio (1..2)**: `"Non ho capito bene, ripeti oppure dì annulla."`
- **Chiusura salvataggio**: `"Aggiunto"` (nuova voce o `SEPARATE`) oppure `"Aggiornato"` (`SUM` o `REPLACE`).
