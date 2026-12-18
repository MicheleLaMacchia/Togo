# Regole di classificazione offline, lessico semantico ed ereditarietà

Companion canonico di `SPEC.md` (`SPEC-categorizzazione-intelligente`). Definisce il contratto del motore `CategorySuggestionEngine` (layer `domain/`), i segnali di scoring, le soglie di confidenza, i modificatori di contesto, l'ereditarietà `"Simile a…"` e il parcheggio `"Classifica dopo"`.

## Interfaccia di dominio attesa

```kotlin
enum class SuggestionConfidence { HIGH, MEDIUM, LOW }

enum class SuggestionReason {
    SEMANTIC_LEXICON,
    CATALOG_PRODUCT_MATCH,
    TAXONOMY_NAME_MATCH,
    USER_HISTORY_OR_RULE,
    CONTEXT_MODIFIER,
}

data class CategorySuggestion(
    val level1Id: Long,
    val level1Name: String,
    val level2Id: Long,
    val level2Name: String,
    val level3Id: Long,
    val level3Name: String,
    val confidence: SuggestionConfidence,
    val score: Double,
    val reason: SuggestionReason,
    val exampleProducts: List<String>, // fino a 3 nomi di prodotti canonici già in quel L3
)

data class CategorySuggestionResult(
    val query: String,
    val suggestions: List<CategorySuggestion>, // max 3, ordinati per score desc, distinti per level3Id
    val topConfidence: SuggestionConfidence,   // LOW se suggestions è vuota
)
```

## Pipeline di scoring (100% offline, deterministica)

Input: `rawProductName: String`, optional `hint: String? = null` (es. indizio vocale `"surgelati"` o `"simile ai piselli"`), più snapshot di tassonomia (`L1/L2/L3`), prodotti canonici + sinonimi e regole apprese.

### Step 1 — Normalizzazione e tokenizzazione
- Normalizzazione tramite `ProductNameNormalizer.normalize` (lowercase, accent-folding, rimozione punteggiatura, collasso spazi).
- Rimozione stopwords italiane (`di`, `da`, `del`, `della`, `dei`, `delle`, `al`, `alla`, `con`, `per`, `in`, `senza`, `tipo`, `stile`).
- Stemming leggero italiano sui token con lunghezza ≥ 4 (singolari/plurali `-i/-e/-a/-o`, diminutivi/alterati comuni `-ini/-ino/-ine/-etti/-etto/-oni/-one`, mantenendo anche il token originale così `fagiolini` non collassa ciecamente su `fagioli` prima del lookup lessicale esatto).

### Step 2 — Segnali e pesi

Ogni candidato `level3Id` accumula punteggio dai seguenti segnali (punteggio combinato normalizzato su scala `0.0..1.0`):

1. **Lessico semantico curato (`SEMANTIC_LEXICON`, peso base `0.90` su match esatto / `0.75` su token principale)**
   - Mappa termini alimentari e non-alimentari italiani comuni non coperti direttamente dai 892 prodotti canonici al nome canonico del L3 target (risolto dinamicamente contro la tassonomia caricata, mai con ID hardcoded fragili).
   - Deve includere famiglie ad alta frequenza mancanti o soggette a falsi amici (es. `fagiolini`/`taccole`/`cornetti`/`fagiolo verde` → `Legumi freschi`; `burrata`/`stracciatella`/`primo sale` → `Ricotta e altri formaggi freschi`; `pinoli`/`pistacchi`/`anacardi` → `Frutta a guscio`; `avocado`/`mango`/`papaya` → `Altra frutta fresca`; `kombucha`/`kefir d'acqua`; `hummus`/`guacamole`/`tzatziki`; `pesto di *` → `Sughi, pesti e salse da cucina`; `pane *`/`focaccia *`; ecc.).
   - Regola anti-falso-amico: se il termine esatto è nel lessico semantico (es. `fagiolini` → `Legumi freschi`), il match di radice parziale su altri prodotti (es. `Fagioli Cannellini` → `Legumi secchi`) non può superarlo in assenza di modificatore di contesto esplicito (`secchi`, `in scatola`, `in lattina`).

2. **Modificatori di contesto (`CONTEXT_MODIFIER`, boost `+0.35` / penalità `-0.25`)**
   - Rilevati sia nel nome prodotto sia nell'eventuale `hint` vocale:
     - `surgelat*`, `congelat*`, `freezer`, `gelat*` → boost su L1 `Surgelati` (es. `fagiolini surgelati` sposta il Top-1 da `Ortofrutta › Legumi freschi` a `Surgelati › Frutta e verdura surgelate › Verdure e legumi`).
     - `fresc*`, `sfus*`, `dal fruttivendolo`, `orto` → boost su L1 `Ortofrutta` o reparti freschi (`Latte, uova e gastronomia`, `Pesce fresco`, `Carne e salumi`).
     - `in scatola`, `in lattina`, `in barattolo`, `in vetro`, `conservat*`, `sott'olio`, `sottolio`, `sottaceto` → boost su `Dispensa › Conserve e piatti pronti` (es. `Legumi in scatola e in vaso`, `Verdure conservate, sott'oli e sottaceti`).
     - `secc*`, `essiccat*`, `disidratat*` → boost su L3 `Legumi secchi` / `Frutta essiccata e disidratata`.
     - `bio`/`biologic*`, `senza glutine`, `vegan*`, `integrale` → neutri sul reparto (non spostano la categoria principale, salvo `bevanda di *` / `latte di *` vegetale → `Bevande vegetali`).
     - `detersiv*`, `detergent*`, `pulizia`, `casa`, `bagno`, `bucato`, `piatti` → boost su L1 `Pulizia e consumabili casa` / `Igiene e cura della persona` (impedisce falsi positivi alimentari su nomi come `"detersivo piatti al limone"`).

3. **Match su prodotti canonici e sinonimi (`CATALOG_PRODUCT_MATCH`, peso `0.55..0.85`)**
   - Token principale in comune con `CANONICAL_PRODUCT` o `SYNONYM` (es. `"pesto di pistacchio"` matcha `"Pesto"` → `Sughi, pesti e salse da cucina`; `"latte di avena barista"` matcha `"Latte di avena"` → `Bevande vegetali`).
   - I prodotti `is_user_defined = 1` già creati dall'utente e le `LEARNED_RULE` esistenti ricevono un piccolo bonus di coerenza (`+0.05`, ragione `USER_HISTORY_OR_RULE`).

4. **Match sui nomi tassonomici L3 / L2 / L1 (`TAXONOMY_NAME_MATCH`, peso `0.45..0.75`)**
   - Particolarmente utile quando l'utente inserisce un nome composto o fornisce un indizio vocale di reparto (es. `"formaggi"`, `"surgelati"`, `"igiene orale"`, `"animali"`).
   - Se un indizio vocale matcha un L1 o un L2 (es. `"surgelati"` o `"frutta fresca"`), il motore seleziona l'L3 più coerente sotto quel ramo combinando i token del prodotto; se nessun L3 emerge, sceglie l'L3 generico del ramo (es. `"Altra frutta fresca"`, `"Altri ortaggi freschi"`) o il primo L3 più popolato del ramo.

### Step 3 — Soglie di confidenza e comportamento UI/Voce

| Confidenza | Soglia score Top-1 | Comportamento Manuale (`NewProductForm`) | Comportamento Vocale (`VoiceDialogEngine`) |
|---|---|---|---|
| `HIGH` | `>= 0.72` | Card compatta con Top-1 già pre-selezionato; alternative Top-2/Top-3 come chip; dropdown collassati | Propone Top-1: *"Non ho X in catalogo. Lo aggiungo in [L1], [L3]?"* |
| `MEDIUM` | `0.45 .. < 0.72` | Card compatta con Top-1 pre-selezionato + nota discreta *"Verifica la proposta"*; alternative Top-2/Top-3 in evidenza; dropdown collassati | Propone Top-1 (stessa formula); `"altra"` scorre facilmente Top-2/Top-3 |
| `LOW` | `< 0.45` o lista vuota | Nessun L3 forzato; mostra subito `"Simile a…"`, `"Classifica dopo"` e i 3 dropdown aperti | Non impone un L3 debole: *"Non ho X in catalogo. Dimmi un prodotto simile o il reparto, oppure dì da classificare o a mano."* |

### Step 4 — Prodotti di esempio per L3
- Per ogni `CategorySuggestion`, vengono allegati fino a **3 nomi di prodotti canonici** già appartenenti a quel `level3Id` (preferendo prodotti preinstallati del catalogo, ordinati per brevità/riconoscibilità o alfabetico), es. `["Fave fresche", "Piselli freschi"]`.
- Gli esempi compaiono nella card compatta di `NewProductForm` e nel selettore di cambio categoria in-place per eliminare l'ambiguità tra categorie dal nome simile.

## Ereditarietà `"Simile a…"`

- Riutilizza `CatalogRepository.search(query)` per cercare tra i prodotti canonici esistenti (inclusi quelli creati dall'utente).
- Selezionando un prodotto `P`:
  - `level1Id = P.level1Id`, `level2Id = P.level2Id`, `level3Id = P.level3Id`.
  - La card compatta si aggiorna mostrando la tripletta ereditata con badge/dicitura *"Da: `<P.name>`"*, restando modificabile tramite `"Modifica categoria"`.
- In vocale, se l'utente pronuncia un indizio come `"simile ai piselli freschi"` o `"come le zucchine"`, `VoiceTurnParser` estrae il riferimento (`piselli freschi` / `zucchine`), lo risolve tramite `ResolveVoiceProductUseCase` / `CatalogRepository.search` e usa la tripletta del prodotto trovato come proposta immediata da confermare.

## Parcheggio rapido `"Classifica dopo"`

- Usa i due Livelli 3 già presenti nel catalogo sotto `Altri acquisti › Beni da classificare`:
  - **Alimentari da classificare** (lookup per nome case-insensitive, oggi id `454`);
  - **Non alimentari da classificare** (lookup per nome case-insensitive, oggi id `455`).
- In manuale: due scelte immediate (`Alimentare` / `Non alimentare`) oppure un pulsante `"Classifica dopo"` che seleziona `Alimentari da classificare` di default con toggle immediato verso `Non alimentari da classificare`.
- In vocale: `"da classificare"` → `Alimentari da classificare`; `"non alimentare da classificare"` / `"non alimentari"` → `Non alimentari da classificare`.

## Casi di test obbligatori (regressione semantica)

| Input prodotto (+ eventuale indizio) | Top-1 atteso (`L1 › L2 › L3`) | Confidenza minima |
|---|---|---|
| `"fagiolini"` | `Ortofrutta › Ortaggi freschi › Legumi freschi` | `HIGH` |
| `"fagiolini surgelati"` | `Surgelati › Frutta e verdura surgelate › Verdure e legumi` | `HIGH` |
| `"fagiolini in scatola"` | `Dispensa › Conserve e piatti pronti › Legumi in scatola e in vaso` | `MEDIUM` |
| `"pesto di pistacchio"` | `Dispensa › Oli, condimenti e salse › Sughi, pesti e salse da cucina` | `HIGH` |
| `"burrata di bufala"` | `Latte, uova e gastronomia › Formaggi › Mozzarella, burrata e fiordilatte` | `HIGH` |
| `"detersivo piatti al limone"` | `Pulizia e consumabili casa › Piatti e lavastoviglie › Detersivi per piatti a mano` (non Ortofrutta!) | `HIGH` |
| `"fagiolini"` + hint `"surgelati"` | `Surgelati › Frutta e verdura surgelate › Verdure e legumi` | `HIGH` |
| `"xzqwert123"` (stringa senza senso) | Nessuna proposta forzata | `LOW` |
