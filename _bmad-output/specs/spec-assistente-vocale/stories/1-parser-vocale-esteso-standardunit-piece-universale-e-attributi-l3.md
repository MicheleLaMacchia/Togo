---
title: 'Story 1: Parser vocale esteso, StandardUnit.PIECE universale e attributi L3'
type: 'feature'
created: '2026-12-14'
status: 'done'
route: 'dispatch'
review_loop_iteration: 0
baseline_revision: '7bdce3c7157407a528a997e1c2f74b4a79702883'
context:
  - '{project-root}/_bmad-output/specs/spec-assistente-vocale/SPEC.md'
  - '{project-root}/_bmad-output/specs/spec-assistente-vocale/state-machines.md'
  - '{project-root}/_bmad-output/specs/spec-assistente-vocale/brownfield.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** Il parser vocale attuale non rimuove gli articoli determinativi (`"aggiungi la pizza"` fallisce), supporta solo numeri 1–10 e non estrae marca o conservazione; inoltre `StandardUnit.PIECE` manca dalla maggior parte dei gruppi merceologici e `ProductAttribute.forLevel3` non riflette molti L3 di `catalog.db`, mentre `quantityLabel` vive solo nel layer UI e `vasetto` è mappato su `POT` ("pentola") anziché `JAR`.

**Approach:** Estendere nel dominio puro `VoiceCommandParser` e `ParsedCommand`, promuovere la formattazione italiana di quantità/unità in `domain/model`, garantire `StandardUnit.PIECE` in coda ai gruppi di `ProductUnitResolver` (+ regola `"pizze e focacce"`) e riallineare `ProductAttribute.forLevel3` alla tassonomia corrente del catalogo.

## Boundaries & Constraints

**Always:**
- Mantenere retrocompatibilità per `ParsedCommand(...)` e per gli import/signature usati da `ItemRow.kt`, `HistoryScreen.kt` e relativi test.
- Mantenere invariata l'unità primaria (prima posizione) di `ProductUnitResolver` nel flusso manuale, aggiungendo `StandardUnit.PIECE` in coda ai gruppi che non lo contengono, salvo `"pizze e focacce"` → `[PIECE, PACKAGE, GRAM]`.
- Allineare `"vasetto|vasetti|barattolo|barattoli"` a `StandardUnit.JAR` e `"pentola|pentole"` a `StandardUnit.POT` in coerenza con `StandardUnit.italianName`.

**Never:**
- Aggiungere un nuovo valore enum `StandardUnit.UNIT` o modificare lo schema Room.
- Rompere il match esistente delle varianti in `VoiceCommandParser` (es. `"pane integrale"` -> `productName = "pane"`, `variant = "Integrale"`).

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Articolo determinativo | `"aggiungi la pizza"`, `"metti l'olio"`, `"prendi gli spaghetti"` | `productName = "pizza"`, `"olio"`, `"spaghetti"` | N/A |
| Numeri estesi e composti | `"duecento grammi di farina"`, `"un chilo e mezzo di mele"`, `"2 etti di prosciutto"` | `200.0 GRAM`, `1.5 KILOGRAM`, `200.0 GRAM` | Split multi-prodotto su `e` non spezza `e mezzo/mezza` |
| Sinonimi unità default e vasetto | `"3 unità di mele"`, `"2 vasetti di yogurt"` | `3.0 PIECE`, `2.0 JAR` (`"2 vasetti"`) | `"pentola"` resta `POT` |
| Frase con marca e conservazione | `"aggiungi 2 pizze surgelate Buitoni"` con `knownBrands = ["Buitoni"]` | `quantity=2.0`, `brand="Buitoni"`, `condition="surgelato"`, query prodotto utilizzabile | Se `brand` svuoterebbe `productName`, non rimuoverlo |
| `PIECE` universale su catalogo | Tutti i nodi L1/L2/L3 di `catalog.db` | Ogni `ProductUnitResolver.forProduct` contiene `StandardUnit.PIECE`; default primario cibo preservato (`Latte -> LITER`, `Mele -> KILOGRAM`, `Pizza Surgelata -> PIECE`) | Nessuna lista vuota |
| Formattazione condivisa | `quantityLabel(2.0, PIECE)`, `quantityLabel(1.0, JAR)` | `"2 pezzi"`, `"1 vasetto"` disponibili da `domain.model` | `NaN`/`Infinite`/`0.0` -> `"0 ..."` |

</frozen-after-approval>

## Code Map

- `app/src/main/java/it/togo/app/domain/model/StandardUnit.kt` -- aggiungere `formatQuantity`, `StandardUnit.italianName`, `quantityLabel` in `it.togo.app.domain.model`.
- `app/src/main/java/it/togo/app/presentation/activelist/ItemRow.kt` -- delegare `quantityLabel`/`formatQuantity`/`italianName` alle funzioni di dominio.
- `app/src/main/java/it/togo/app/domain/parser/ParsedCommand.kt` -- aggiungere `brand: String? = null` e `condition: String? = null` retrocompatibili.
- `app/src/main/java/it/togo/app/domain/parser/VoiceCommandParser.kt` -- aggiungere `knownBrands`, articoli determinativi/contrazioni, numeri estesi + `e mezzo` + `etti*100`, unità `"unità"`/`vasetto->JAR`, estrazione `brand` e `condition`.
- `app/src/main/java/it/togo/app/domain/product/ProductUnitResolver.kt` -- aggiungere `StandardUnit.PIECE` in coda a tutti i gruppi + regola `"pizze e focacce"`.
- `app/src/main/java/it/togo/app/domain/model/ProductAttribute.kt` -- riallineare `forLevel3` alle categorie reali di `catalog.db`.

## Tasks & Acceptance

**Execution:**
- [x] `app/src/main/java/it/togo/app/domain/model/StandardUnit.kt` -- esportare formattazione italiana condivisa (`formatQuantity`, `italianName`, `quantityLabel`) -- riusabile da UI e TTS senza dipendenze presentation.
- [x] `app/src/main/java/it/togo/app/presentation/activelist/ItemRow.kt` -- far delegare le funzioni `internal` alle funzioni di dominio -- preserva tutti i call-site UI e test esistenti.
- [x] `app/src/main/java/it/togo/app/domain/parser/ParsedCommand.kt` -- estendere `ParsedCommand` con `brand` e `condition` opzionali -- supporta frasi complete vocali.
- [x] `app/src/main/java/it/togo/app/domain/parser/VoiceCommandParser.kt` -- implementare pulizia articoli/verbi, numeri estesi/composti/etti, unità `PIECE`/`JAR`, estrazione `brand` e `condition` -- soddisfa CAP-1, CAP-4 e tutta la matrice I/O.
- [x] `app/src/main/java/it/togo/app/domain/product/ProductUnitResolver.kt` -- aggiungere `PIECE` in coda ai gruppi sprovvisti e aggiungere regola `"pizze e focacce"` -- rende `StandardUnit.PIECE` valida su tutto il catalogo.
- [x] `app/src/main/java/it/togo/app/domain/model/ProductAttribute.kt` -- aggiornare `forLevel3` per coprire tutti gli L3 alimentari/freschi/surgelati/secchi/non-food reali -- abilita domande pertinenti sui turni attributi.
- [x] `app/src/test/java/it/togo/app/domain/parser/VoiceCommandParserTest.kt`, `ProductUnitResolverTest.kt`, `EndToEndRegressionTest.kt` -- aggiornare asserzioni `PIECE` e aggiungere test JVM completi su tutte le righe della matrice.

**Acceptance Criteria:**
- Given il catalogo completo `catalog.db`, when si valuta `ProductUnitResolver.forProduct` su qualsiasi prodotto, then `StandardUnit.PIECE` è sempre presente e il primo elemento merceologico atteso per latte/mele/yogurt/bistecca/caffè resta invariato (`Pizza Surgelata` propone `PIECE` per prima).
- Given un frase vocale italiana con articoli, numeri estesi/composti, unità `"unità"` o `"vasetti"`, marca nota o conservazione, when `VoiceCommandParser.parse` viene invocato, then tutti i campi sono estratti senza lasciare articoli o prefissi sporchi nel `productName`.

## Implementation Notes
- Introdotte `formatQuantity`, `StandardUnit.italianName(quantity)` e `quantityLabel(quantity, unit)` direttamente in `it.togo.app.domain.model` mantenendo i wrapper `internal` in `ItemRow.kt`.
- Esteso `VoiceCommandParser` con lookaround Unicode (`(?<![\p{L}\p{N}’'])...(?![\p{L}\p{N}’'])`) al posto di `\b` Java (critico per `"unità"` accentata), protezione di `"e mezzo"`/`"e mezza"` da `MULTI_PRODUCT_SPLIT`, conversione `etto/etti/hg * 100 -> GRAM`, `vasetto/barattolo -> JAR`, `pentola -> POT`, `unità -> PIECE`, estrazione `knownBrands` e `condition` mantenendo la keyword di conservazione nel `productName` per la ricerca catalogo (`"Pizza Surgelata"`, `"Latte Fresco"`).
- Garantito `StandardUnit.PIECE` su tutti i gruppi di `ProductUnitResolver` (incluso `"pizze e focacce" -> [PIECE, PACKAGE, GRAM]`) e riallineati i rami di `ProductAttribute.forLevel3` ai nomi L3 reali di `catalog.db`.

## Spec Change Log
- Nessuna deviazione rispetto a `SPEC.md` (CAP-1, CAP-4).

## Review Triage Log
- Risolta la sovrapposizione keyword emersa durante i test catalogo: `"Preparati per pane, pizza e dolci"` (`Dispensa`) mantiene `hasVariant` anziché ereditare `hasCondition` di `"pizze e focacce"`, ed evitato il match `"oli"` su `"Filo e scovolini"`.

## Verification

**Commands:**
- `ANDROID_HOME=/opt/android-sdk ./gradlew :app:testDebugUnitTest --init-script /home/antigravity/.gradle/init.d/maven-mirror.gradle --console=plain -Dorg.gradle.jvmargs="-Xmx2g -Dfile.encoding=UTF-8" --tests "it.togo.app.domain.parser.VoiceCommandParserTest" --tests "it.togo.app.domain.product.ProductUnitResolverTest" --tests "it.togo.app.domain.model.StandardUnitTest" --tests "it.togo.app.ItemRowFormattingTest" --tests "it.togo.app.presentation.activelist.ActiveListAccessibilityTest" --tests "it.togo.app.e2e.EndToEndRegressionTest"` -- BUILD SUCCESSFUL (`0` failures).
