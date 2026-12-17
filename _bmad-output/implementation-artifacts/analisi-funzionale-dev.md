# TOGO · Analisi funzionale rispetto al piano BMAD

**Esito — conformità parziale.** Il percorso ordinario di acquisto è riconoscibile e le estensioni hanno una specifica. Ci sono però casi in cui TOGO modifica la lista contro l’intenzione espressa, perde distinzioni tra righe o associa dati preesistenti a un altro prodotto. Consiglio di correggere prima questi casi e di rinviare la dichiarazione di conformità dell’MVP.

**Perimetro** · 16 dicembre 2026 · branch `dev` · commit `ddd6135dd469a0ba7bed0fe67c0934a529333f65`. Analisi di codice, database, test e percorsi utente. Nessuna modifica applicativa.

## Risultati che orientano la decisione

| Verifica | Esito | Significato |
|---|---|---|
| 247 test JVM del progetto | 247 superati | 242 di dominio e catalogo, più 5 di accettazione. Copertura parziale. |
| 892 comandi testuali con nome esatto | 714 diretti, 151 tra le scelte, 27 problematici | Prima risposta del motore conversazionale, prima del salvataggio. |
| Negazioni sui duplicati | “Non sommare” porta da 1 a 3 | Scrittura riprodotta con il motore reale e una lista in memoria. |
| Regole e identità dei prodotti | Due collisioni riprodotte | SQLite sostituisce una regola e può riassegnare un identificativo eliminato. |
| Catalogo distribuito | 892 su almeno 1.400 | Mancano almeno 508 prodotti rispetto al minimo iniziale. |

## Quale piano ho usato

Ho confrontato il [brief](../planning-artifacts/briefs/brief-Togo-2026-09-20/brief.md), il [PRD originario](https://github.com/MicheleLaMacchia/Togo/blob/b3b7d22d5a8c49d3b07fac45deb5b1eab06634d2/_bmad-output/planning-artifacts/prds/prd-Togo-2026-09-20/prd.md) al commit `b3b7d22` e le [epiche iniziali 1–7](https://github.com/MicheleLaMacchia/Togo/blob/3d519a3e8010472ce1aee520fc0be47689fa0575/_bmad-output/planning-artifacts/epics.md) al commit `3d519a3` con il [PRD attuale](../planning-artifacts/prds/prd-Togo-2026-09-20/prd.md), le [epiche 8–13](../planning-artifacts/epics.md) e i criteri delle singole storie. Il PRD è stato aggiornato nello stesso commit in esame. Usarlo da solo nasconderebbe parte dell’evoluzione.

Le specifiche successive di [assistente vocale](../specs/spec-assistente-vocale/SPEC.md), [Da fare](../specs/spec-cose-da-fare/SPEC.md), [tassonomia](spec-catalogo-tassonomia-proposta.md) e [interazione](../planning-artifacts/ux-designs/ux-Togo-2026-10-07/EXPERIENCE.md) motivano diversi cambi di perimetro. Quando due fonti divergono, indico quale comportamento suggerisco di adottare.

**Come leggere i rilievi.** P0 indica scritture indesiderate o alterazione dei dati da affrontare prima del rilascio. P1 indica errori funzionali o decisioni di prodotto importanti. P2 indica miglioramenti e allineamenti. Le priorità sono una proposta dell’analisi. I riferimenti Kotlin usano il nome univoco del file sotto `app/src/main/java/it/togo/app` e le righe del commit esaminato.

## Copertura funzionale

| Piano | Riscontro su dev | Valutazione |
|---|---|---|
| FR-1 · Voce manuale | Ricerca, selezione, modifica, conferma e rimozione presenti. Quantità omissibile. | Parziale · 07 |
| FR-2 · Consultazione | Tre livelli e nomi ordinati. L’ordine dei reparti cambia rispetto al piano. | Parziale · 12 |
| FR-3 · Vocale | Dialogo, disambiguazione, dati mancanti e passaggio al manuale. Candidati talvolta errati. | Parziale · 02, 08 |
| FR-4 · Consenso | “No” e “annulla” semplici funzionano. Alcune negazioni attivano una scrittura. | Difetto · 01 |
| FR-5 · Categorie e regole | Correzione esplicita, proposta di memorizzazione, gestione regole. Collisioni e riuso improprio. | Difetti · 03, 06 |
| FR-6 · Quantità | Conversioni peso e volume e blocco delle somme incompatibili. Flaconi e input non validi scoperti. | Parziale · 08, 14 |
| FR-7 · Duplicati | Scelte disponibili, criteri di confronto diversi tra percorsi. | Difetti · 05, 13 |
| FR-8 · Acquisto | Spunta reversibile, Presi e conclusione in transazione. | Coerente con 2.4–2.5 · 11 |
| FR-9 · Storico | Ricerca e riaggiunta con attributi, senza categoria corretta della singola voce. | Parziale · 11 |
| FR-10 · Condivisione | Selezione, filtri e testo leggibile. Possibile arrotondamento con perdita. | Parziale · 14 |
| FR-11 · Catalogo | Ricerca locale, tassonomia e sinonimi. Copertura e navigazione diverse dal piano. | Parziale · 09, 10 |
| FR-12 · Estensioni | Prodotti e L3 locali con controlli. Rischio dopo eliminazione e ricreazione. | Difetto · 04 |
| FR-13 · Attributi | Marca, variante e conservazione presenti. Regole di pertinenza diverse. | Parziale · 08, 10 |
| FR-14 · Proposte centrali | Rinviate esplicitamente come sincronizzazione, barcode e collaborazione. | Fuori MVP |
| Epiche 8–10 · Da fare | Aggiunta, modifica, spunta, conclusione, navigazione e ritorno. | Coerente nel flusso base · 16 |
| Epiche 11–12 · Scambio | Tre scelte, anteprima e transazione. Eccezioni su righe ripetute e blocchi vuoti. | Parziale · 13–15 |
| Epiche 6 e 13 · Qualità | Semantica, temi e persistenza locale presenti. Backup e verifiche su dispositivo aperti. | Da validare · 17 |

La matrice copre i requisiti funzionali e le estensioni individuate. “Coerente” indica riscontro nel percorso esaminato. La verifica su Android resta necessaria per dichiarare conclusa l’accettazione.

## Assistente vocale e consenso

### 01 · P0 · Una negazione può modificare la lista

**Piano.** FR-4, FR-7, SM-C2 e assistente CAP-5/6 richiedono una decisione univoca. Un dubbio interrompe il salvataggio. Nel dialogo duplicati la scelta stessa vale come conferma finale.

**Implementazione.** Il parser cerca parole chiave in ordine di priorità. Riconosce alcune negazioni, ma intercetta anche verbi preceduti da “non”. Nel riepilogo può bastare la prima parola affermativa. Il motore scrive subito dopo aver riconosciuto una scelta valida.

**Prova JVM.** Ogni riga riparte da una pizza in lista e una proposta di altre due, salvo l’ultima che parte dalla lista vuota.

| Risposta trascritta | Risultato osservato | Risultato atteso |
|---|---|---|
| “Non sostituire” | Sostituisce 1 con 2 | Resta 1 |
| “Non sommare” | Somma e porta a 3 | Resta 1 |
| “Somma o sostituisci” | Sostituisce con 2 | Resta 1 e chiede chiarimento |
| “Annulla” | Resta 1 | Resta 1 |
| “Sì ma cambia la quantità” | Inserisce 2 | Nessun inserimento |

**Intervento.** Accettare solo intenzioni affermative univoche. Davanti a negazioni, alternative o correzioni mantenere la bozza, ripetere le scelte o proporre il percorso manuale. Aggiungere “conferma”, oggi non riconosciuto dal parser a differenza di “confermo”. Verificare anche l’assenza di chiamate di scrittura per le frasi ambigue.

**Evidenza.** `VoiceTurnParser.kt:186–227,278–290`, `VoiceDialogEngine.kt:469–511`. Prove sul testo già trascritto, con il motore di produzione e il repository in memoria dei test.

### 02 · P1 · Il nome esatto può scomparire dalle proposte

**Piano.** FR-3, FR-11 e CAP-2 prevedono il riconoscimento del prodotto e una scelta utile quando ci sono più alternative.

**Implementazione e prova.** Il parser può eliminare preposizioni o separare qualificatori. Se la ricerca fallisce il motore riprova con la prima parola e mostra al massimo cinque candidati. “Latte di Soia” diventa una ricerca per “latte”. Le opzioni vanno da Pane al Latte a Latte Parz. Scremato e manca il prodotto richiesto. “Panna vegetale da cucina” seleziona l’ID di Panna da Cucina prima della conferma. La prova non implica che l’utente lo salvi.

**Intervento.** Cercare prima il nome completo normalizzato e i sinonimi esatti, poi classificare i risultati per pertinenza prima di limitarli. Il prodotto esplicitamente nominato deve rimanere selezionabile. Ripetere i 892 casi dell’allegato e verificare a parte i plurali.

**Evidenza.** `ResolveVoiceProductUseCase.kt:39–77`, `VoiceDialogEngine.kt:252–293`, `CatalogQueries.kt:24–45`.

## Integrità dei dati personali

### 03 · P0 · Una seconda regola può cancellare la prima

**Piano.** FR-5 richiede che la memoria rispetti le scelte esplicite. Il PRD attuale precisa che ogni regola è identificata dalla coppia espressione e prodotto. Si deve poter ricordare la stessa parola per due prodotti diversi.

**Implementazione.** La ricerca del repository usa entrambi i campi. L’indice univoco di SQLite, invece, considera solo l’espressione. Se la coppia è nuova, il DAO inserisce con sostituzione in caso di conflitto.

**Prova SQLite.** Su una copia in memoria del catalogo, due inserimenti con espressione “latte”, prima per Latte Intero (531) e poi per Latte Scremato (533), lasciano solo la seconda regola. Anche una regola disattivata può essere sostituita. Chi ha dato il consenso per il secondo prodotto perde la personalizzazione del primo.

**Intervento.** Migrare l’indice su espressione normalizzata e ID prodotto, aggiornare solo la coppia corrispondente e trattare eventuali collisioni durante la migrazione. L’operazione di lettura e scrittura deve essere atomica. Le regole già sovrascritte non sono ricostruibili dal solo stato finale.

**Criterio di chiusura.** Creare due regole con la stessa espressione, disattivarne una, aggiornare l’altra e riaprire l’app. Entrambe devono essere presenti e indipendenti.

**Evidenza.** `LearnedRuleEntity.kt:8–13`, `LearnedRulesDao.kt:29–37`, `RoomLearnedRulesRepository.kt:58–70`, indice `idx_learned_rule_expression` dell’asset.

### 04 · P0 · Un prodotto eliminato può cambiare identità in lista e nello storico

**Piano.** FR-9 e FR-12 richiedono riutilizzo e modifica sicuri. Il messaggio “Elimina prodotto” promette che le voci già in lista o nello storico restano invariate.

**Implementazione.** L’app conserva nome e riferimento numerico quando elimina il prodotto. L’asset definisce una chiave intera senza garanzia di non riuso. In lettura prevale il nome del prodotto trovato per ID rispetto alla copia salvata sulla voce.

**Prova SQLite.** Ho creato A, mantenuto riferimenti in lista e nello storico, eliminato A e creato B. Entrambi hanno ricevuto l’ID 1746. Applicando la precedenza di lettura del codice, entrambe le vecchie righe mostrano B. Il caso riguarda il riuso dell’ID massimo sullo schema dell’asset. La sequenza completa via Room va confermata su dispositivo.

**Intervento.** Conservare un’identità stabile, per esempio ritirando il prodotto dalle ricerche senza cancellarne l’identità. In alternativa migrare a ID mai riutilizzati, considerando anche quelli ancora referenziati. Verificare cancellazione diretta e cancellazione di un L3 con i suoi prodotti. Dopo riavvio, riaggiunta e condivisione, A deve restare A.

**Evidenza.** `CatalogDao.kt:238–283`, `RoomCatalogRepository.kt:86–111`, `ActiveListViewModel.kt:158–163`, `HistoryViewModel.kt:59–64,153`, `UserProductsScreen.kt:123–126`.

## Duplicati e correzione della categoria

### 05 · P1 · La riga scelta per la somma può essere quella sbagliata

**Piano.** FR-7 e storia 3.5 definiscono un duplicato per prodotto e L3 effettivo. Gli attributi distinguono le righe solo su scelta esplicita. Somma richiede unità compatibili. La storia 3.5 include anche “Presi”, mentre la successiva CAP-6 vocale specifica una voce attiva non spuntata.

**Implementazione.** Manuale e voce cercano per solo prodotto. La query prende una sola riga, prima attiva e poi più vecchia, includendo anche Presi. Le tre scelte sono disponibili e la compatibilità viene verificata. Con Somma, i nuovi attributi valorizzati possono sostituire i precedenti e la riga torna attiva. Il dialogo manuale segnala Presi, il riepilogo vocale dice genericamente “già in lista”.

**Divergenza.** Se esistono due righe separate con L3 diversi, una nuova quantità per il secondo L3 può essere offerta sulla prima riga. Anche due marche scelte separatamente possono finire sotto un’unica marca. Sommare a un prodotto già preso può riportare tra gli acquisti anche la quantità già comprata. Lo storico usa un criterio ancora diverso, descritto nel rilievo 11.

**Intervento.** Risolvere prima il L3, cercare tutte le righe compatibili e identificare quella interessata quando ce n’è più di una. Mostrare marca, variante, quantità e stato prima dell’unione. Suggerisco di trattare Presi a parte con una richiesta esplicita di riapertura. Allineare la storia 3.5 e CAP-6.

**Verifica.** Due righe dello stesso prodotto con categorie o marche differenti, una terza spuntata e un nuovo inserimento. Nessuna riga estranea deve cambiare. Sommare 500 g a 1 kg deve dare 1,5 kg. Con kg e pezzi, Somma deve restare indisponibile.

**Evidenza.** `ShoppingItemDao.kt:17–22`, `AddItemViewModel.kt:1485–1504`, `ResolveShoppingItemDuplicateUseCase.kt:62–77,127–177`, `VoiceDialogEngine.kt:714–731`, `VoicePromptBuilder.kt:112–132`. Analisi del codice.

### 06 · P1 · Una regola può applicarsi fuori contesto

**Piano.** FR-5 e storia 3.6 prevedono correzione annullabile, regola solo su consenso e data dell’ultima applicazione.

**Implementazione e divergenza.** Il form protegge una correzione esplicita e chiede “Ricorda”. Se la voce non ha L3 salvato, lista e condivisione cercano invece l’ultima regola del prodotto anche per un’altra espressione. Una voce generica può quindi cambiare reparto. La data visualizzata come ultima applicazione viene aggiornata in modifica o riattivazione, ma non nel normale ramo di lettura della regola. La schermata permette di correggere nuovamente la categoria, senza esporre il ripristino parziale e totale previsto dopo l’applicazione.

**Intervento.** Salvare sempre il L3 deciso per la voce. Applicare la regola per coppia al momento dell’inserimento, aggiornare la data solo all’uso effettivo e collegare il ripristino al riepilogo. Verificare una correzione A → B → C e una seconda espressione dello stesso prodotto senza regola.

**Evidenza.** `AddItemViewModel.kt:656–682,1198–1298,1434`, `ActiveListViewModel.kt:141–164`, `ShareListUseCase.kt:45–64`, `LearnedRuleManager.kt:65–72,95–100`, `LearnedRulesScreen.kt:455`, `CorrectCategoryUseCase.kt:40–58`.

## Inserimento e attributi

### 07 · P1 · Quantità e unità sono obbligatorie solo sulla carta

**Piano.** FR-1, FR-3 e FR-6 iniziali richiedono valore positivo e unità prima del salvataggio. La storia 2.2 conferma il vincolo manuale. La specifica vocale successiva CAP-3/4 permette di saltare la quantità o di usare pezzi se si dice solo un numero.

**Implementazione.** Nel manuale si può avanzare lasciando il campo vuoto, anche in modifica. La conferma memorizza 0 come valore convenzionale e un’unità tecnica. La UI omette entrambi. Digitare esplicitamente zero è invece bloccato. A voce “salta” può lasciare la quantità assente. Le conversioni valide e il controllo della somma sono presenti.

**Divergenza.** Il percorso rapido è intenzionale e coperto da test, ma il PRD continua a promettere dati completi. “Latte” senza quantità non è sommabile. Nello scambio testuale quantità assente e quantità errata possono confondersi.

**Intervento.** Per rispettare il piano originale, chiedere valore e unità prima della conferma. Se si vuole mantenere la cattura rapida, raccomando di distinguere una voce “da completare” da una misurata, con stato esplicito, vincoli e visualizzazione coerenti in lista, voce, storico e scambio. Prima della migrazione stabilire come trattare gli zeri preesistenti.

**Verifica.** Provare campo vuoto, azzeramento, 0, valore negativo, 1,5 e solo numero via voce. La scelta adottata deve risultare leggibile al riepilogo e dopo riapertura.

**Evidenza.** `AddItemUiState.kt:103–122`, `AddItemViewModel.kt:1420–1427,1646–1650`, `VoiceDialogEngine.kt:134–164,604–620`, test `AddItemViewModelQuantityTest.kt:64` consultato.

### 08 · P1 · Unità sconosciute e attributi interpretati in modo diverso

**Piano.** FR-6 include flaconi, etti e confezioni. FR-13 vuole attributi pertinenti, selezionabili e correggibili. CAP-1 cita espressamente la pizza surgelata Buitoni.

**Prova JVM.** “Due etti di prosciutto” produce 200 g e l’ordine delle parole in “latte due litri” funziona. “Aggiungi due flaconi di shampoo” porta invece al form per un prodotto assente chiamato “Flaconi shampoo”. Nel turno quantità “due flaconi” diventa due pezzi. Il modello non ha un flacone. “Pacco” confluisce in confezione e “barattolo” in vasetto.

**Attributi.** Al primo uso “metti due confezioni di pizza surgelata Buitoni” lascia Buitoni nel nome e riapre tre scelte. Se la marca viene detta nel turno dedicato il percorso riesce. Il form manuale mostra sempre marca e variante, anche quando il vocale omette una delle domande in base al L3. La conservazione nel form è una lista chiusa. La storia 2.2 la descrive così, mentre FR-13 ammette testo libero.

**Intervento.** Unificare dizionario, unità compatibili e attributi. Chiedere conferma di un’unità esplicita sconosciuta anziché scartarla. Separare le parole residue dal nome riconosciuto proponendole come marca da confermare. Verificare il primo uso anche con archivio marche vuoto.

**Evidenza.** `StandardUnit.kt:16–28`, `VoiceCommandParser.kt:58–75`, `VoiceTurnParser.kt:78–111`, `ProductAttribute.kt:40–48`, `AttributeSection.kt:75–99,195–199`.

## Catalogo e ricerca locale

### 09 · P1 · La nuova tassonomia riduce la copertura prevista

**Piano.** FR-11 e storia 1.4 chiedono almeno 1.000 prodotti alimentari e 400 non alimentari, senza contare varianti o sinonimi, con categorie popolate. Il percorso deve consentire la navigazione dal primo livello al prodotto. La struttura di partenza era dichiarata modificabile.

**Prova sul database distribuito.** Ho contato 22 reparti L1, 100 gruppi L2, 455 famiglie L3, 892 prodotti e 10.050 termini in SYNONYM. Due L2 e 64 L3 non hanno prodotti. Il totale è inferiore anche alla sola soglia alimentare. La classificazione attuale contiene reparti misti come Infanzia, quindi non ho attribuito quote arbitrarie ai due insiemi.

**Divergenza documentata.** La [proposta di tassonomia](../../proposta-tassonomia-prodotti.md) e la specifica successiva fissano un nuovo catalogo. Il test dell’asset richiede proprio 892 prodotti. È corretto per questa revisione, ma non dimostra l’obiettivo iniziale. Il cambio 4→5 non aggiorna i cataloghi esistenti. A parità di versione dell’app due dispositivi possono quindi avere assortimenti diversi.

**Percorso utente.** Il form per un nuovo prodotto consente L1 → L2 → L3. La ricerca ordinaria interroga nomi, sinonimi e L3 popolati, senza un equivalente percorso progressivo da L1 per scegliere prodotti già presenti.

**Intervento.** Decidere se mantenere 1.000 + 400. In tal caso classificare i reparti misti, deduplicare prima del conteggio e colmare le lacune. Altrimenti aggiornare PRD, storia 1.4 e criteri UX con la copertura effettivamente approvata. Prevedere una versione del catalogo distinta dallo schema Room, una migrazione che preservi riferimenti locali e una navigazione per reparto.

**Evidenza.** `app/src/main/assets/catalog.db`, `CatalogAssetTest.kt:57–97`, `CatalogMigration.kt:6–15`, `RoomCatalogRepository.kt:26–63`, `AddItemBottomSheet.kt:524–580`, `NewProductForm.kt`.

### 10 · P1 · Varianti separate e plurali mancanti

**Piano.** PRD §4.1 e FR-11/13 usano Latte intero e Latte scremato come esempio di un solo prodotto con variante. Sono previsti fino a tre sinonimi verificati, comprese forme comuni singolari e plurali.

**Prova.** Latte (551), Latte Intero (531) e Latte Scremato (533) sono tre ID nello stesso L3. Il controllo per ID può quindi ignorare una sovrapposizione. Tutti gli 892 prodotti superano tre righe tecniche di ricerca, incluse forme Bio generate e il nome stesso. Non equivalgono a sinonimi editoriali verificati. “Aggiungi due mele” propone Aceto di Mele, Idromele e Sidro di mele. “Aggiungi le banane” apre il form nuovo prodotto, benché esista Banana (6).

**Intervento.** Separare alias editoriali, forme morfologiche e varianti. Dare precedenza ai termini interi e alle famiglie di prodotto. Consolidare gli ID solo con rimappatura di storico e regole. Come controllo, richiedere che “mele” conduca alle varietà di mela e “banane” a Banana.

**Evidenza.** `tools/generate_catalog.py:255–260,321–350`, `CatalogQueries.kt:35–45`, `ResolveVoiceProductUseCase.kt:39–77`. La ricerca manuale può offrire anche la categoria “Mele e pere”.

## Acquisto, storico e ordine dei reparti

### 11 · P1 · La categoria corretta non sopravvive allo storico

**Piano.** FR-8/9 richiedono depennamento e riuso con categoria e dati strutturati. Le storie 2.4–2.5 precisano che la spunta è reversibile in Presi e solo “Concludi spesa” archivia. È un’evoluzione coerente del percorso di acquisto.

**Implementazione.** La conclusione raggruppa per prodotto, attributi e famiglia di unità, aggiorna lo storico e cancella le righe in una transazione. Lo storico conserva quantità, unità, nome e attributi, ma non il L3 della voce. La riaggiunta consulta prodotto e regole correnti. Se esiste già la stessa variante attiva mostra “Già nella lista”, come da storia 5.1. Una marca diversa passa come altra riga.

**Divergenza.** Correggere una categoria solo per questa spesa, scegliere di non ricordarla, concludere e riaggiungere. Il reparto corretto non è ricostruibile. Righe identiche assegnate a L3 diversi possono anche confluire nello stesso record. Il rientro dallo storico segue criteri diversi dal manuale. Inoltre “Annulla” dopo il checkout reinserisce le voci ma lascia lo storico registrato. Ripetendo l’acquisto il conteggio può crescere due volte.

**Intervento.** Conservare il L3 effettivo in storico e includerlo nel raggruppamento. Se è stato eliminato, chiedere una nuova scelta. Riutilizzare la decisione sui duplicati del rilievo 05. Chiarire se il comando debba annullare l’acquisto o soltanto ripristinare le voci. Nel secondo caso chiamarlo “Rimetti in lista”.

**Verifica.** Correggere una sola volta, concludere e riaggiungere senza regola. Controllare il reparto e la quantità. Ripetere con una riga già presente e con due unità incompatibili. Confermare che “Da fare” resti invariato.

**Evidenza.** `RoomShoppingListRepository.kt:175–281`, `HistoricalItem.kt`, `ShoppingItemCategoryMigration.kt:13–27`, `HistoryViewModel.kt:133–165`, `ActiveListViewModel.kt:603–666`. Analisi del codice.

### 12 · P2 · I reparti seguono l’alfabeto

**Piano.** FR-2, storia 2.1 e UX §4 richiedono un ordine di visita, con i prodotti alfabetici nel gruppo. Il criterio esplicito della storia è il campo `sortOrder` a tutti i livelli.

**Implementazione e impatto.** Lista e testo condiviso ordinano alfabeticamente anche i tre livelli. Sono coerenti fra loro, ma con Ortofrutta e Bevande presenti, Bevande precede Ortofrutta. Nel catalogo i rispettivi ordini sono 1 e 8.

**Intervento.** Usare lo stesso ordinamento per percorso in lista e condivisione, mantenendo alfabetici i prodotti. Se l’ordine alfabetico per reparto è ora preferito, aggiornare la storia e il percorso UX. Verificare anche la deselezione da Presi.

**Evidenza.** `ActiveListViewModel.kt:81–90,192–202,223–250`, `ShareListUseCase.kt:91–124`, `TaxonomyAlphabeticalOrder.kt`.

## Condivisione e importazione

### 13 · P1 · Due righe distinte diventano una sola

**Piano.** FR-7 e FR-10 consentono di mantenere righe separate e prevedono una riga di testo per voce. L’import testuale è successivo. L’anteprima avverte che aggiornerà i prodotti presenti, ma non distingue una collisione con la lista da due righe volutamente separate nello stesso testo.

**Prova JVM.** Con lista iniziale vuota, due righe “Spaghetti 1 kg” e “Spaghetti 2 kg” sotto la stessa categoria producono un piano di due voci. L’esito segnala due prodotti elaborati e un aggiornamento. Resta una sola riga da 2 kg. La ricerca considera anche le righe appena inserite durante la stessa operazione. La seconda sovrascrive la prima. Il caso è riprodotto col catalogo in memoria dei test di importazione.

**Intervento.** Confrontare con una fotografia della lista precedente all’import, usare ogni corrispondenza una volta sola e segnalare in anteprima conflitti e sostituzioni. Conservare le righe separate salvo scelta esplicita. Il criterio consigliato è che una lista condivisa e reimportata su una lista vuota mantenga numero di righe, attributi e quantità. È una proposta di estensione del contratto di import.

**Evidenza.** `ImportShoppingListUseCase.kt:351–422`, `ImportListScreen.kt:287–312`, `ImportListViewModel.kt:165–185`.

### 14 · P1 · Una quantità può cambiare durante lo scambio

**Piano.** FR-6 richiede che valori non positivi e unità ignote vengano corretti. FR-10 richiede una rappresentazione leggibile delle voci.

**Prova JVM.** La condivisione usa un formato arrotondato a due decimali dopo la conversione. 1.001 grammi, cioè milleuno, diventano “1 kg”. In ingresso “Spaghetti 0 kg” viene accettato come Spaghetti, variante “0 Kg”, quantità assente e unità tecnica pezzi. Il parser restituisce l’intera descrizione anche se l’unità finale è ignota. Una voce senza quantità esplicita è un caso diverso da una con un valore errato.

**Intervento.** Usare nel testo una conversione esatta oppure mantenere l’unità originaria. Evidenziare le quantità sospette per riga in anteprima e consentire correzione prima della scrittura. Provare 1001 g, 1001 ml, 0 kg, quantità omessa e un nome con cifre.

**Evidenza.** `ShareListUseCase.kt:133–149`, `StandardUnit.kt:79–106`, `ShoppingListImportParser.kt:279–318`, `ImportShoppingListUseCase.kt:303–318`.

### 15 · P1 · Un blocco Da fare vuoto può passare

**Piano.** CAP-10 e storie 12.4–12.5 richiedono almeno un’azione per blocco e nessuna scrittura in caso di input non valido.

**Prova JVM.** Un primo blocco con solo “+ CASA”, seguito da un secondo con “- URGENTE” e una riga indentata “Telefonare”, produce un’anteprima valida e importa un’azione. Il parser conta l’intestazione come contenuto e la validazione successiva considera l’insieme dei blocchi. Un blocco finale completamente vuoto viene invece respinto.

**Intervento.** Contare le azioni valide per ciascun blocco alla chiusura e a fine testo. Restituire il numero della riga del blocco vuoto. La transazione Room è presente, ma non può correggere un piano già accettato come valido.

**Evidenza.** `ShoppingListImportParser.kt:129–165`, `ImportShoppingListUseCase.kt:139–208,351–443`.

## Da fare, accessibilità e privacy

### 16 · P2 · Il ripristino di un’azione può aggirare il controllo duplicati

**Piano.** La specifica Da fare richiede azioni distinte per testo normalizzato, ambito e urgenza, anche se spuntate. L’eliminazione singola è annullabile. La conclusione elimina solo le spuntate dopo conferma, senza storico.

**Riscontri coerenti.** La pagina ha campi e dati separati dalla spesa. Il modello prevede Casa, Pratiche, Salute, Lavoro e Altro, poi Urgente, A tempo perso ed Eccezionale, quindi ordine alfabetico. La modifica esclude la riga stessa dal controllo. Le azioni in Fatte possono essere deselezionate. Il back da Da fare torna a Spesa. Il codice prevede stati di scorrimento separati e frecce di navigazione.

**Rischio da confermare su dispositivo.** Eliminare “Telefonare”, ricrearla con gli stessi valori prima della scadenza e usare “Annulla”. Il ripristino reinserisce direttamente la vecchia riga senza verificare la nuova. L’indice sulla terna non è univoco. Due ID possono convivere con la stessa chiave. La possibilità di completare questa sequenza nei tempi della UI dipende dal dispositivo.

**Intervento.** Riutilizzare la deduplica anche al ripristino e renderla atomica. Se l’azione esiste, conservarne una sola e informare l’utente. Verificare anche la variante con azione già spuntata, accenti diversi e spazi multipli.

**Evidenza.** `AddActionUseCase.kt`, `UpdateActionUseCase.kt`, `ActionGroup.kt`, `ActiveListViewModel.kt:676–738`, `RoomShoppingListRepository.kt:108–112`, `ActionItemMigration.kt:31–34`, `AppNavigator.kt:112–125`.

### 17 · P1 · La promessa di dati solo locali richiede una decisione sul backup

**Piano.** PRD §§5–8 e assistente vocale richiedono dati locali e trasparenza sull’eventuale invio dell’audio ai servizi di sistema. Il backup cloud è rinviato.

**Implementazione.** Il manifest sorgente richiede microfono e vibrazione. Le informazioni spiegano il riconoscimento Android anche online. Lo stesso manifest abilita il backup e non collega regole di esclusione per il database. I due XML disponibili non escludono dati. Android può includere il database nel backup in base a versione, fornitore e impostazioni. Non ho osservato un trasferimento effettivo.

**Intervento.** Se la promessa è “solo sul dispositivo”, escludere esplicitamente i dati dal backup cloud e definire anche il trasferimento tra dispositivi. Altrimenti chiarire l’eccezione nell’informativa. Verificare manifest risultante e ripristino controllato.

**Evidenza.** `app/src/main/AndroidManifest.xml:4–18`, `res/xml/backup_rules.xml`, `res/xml/data_extraction_rules.xml`, `AboutScreen.kt:127–141`.

### Accessibilità · Verifica aperta

Sono presenti temi, indicatori di focus, ordine semantico, descrizioni delle frecce e azioni accessibili di eliminazione. Verificare con TalkBack il passaggio a Presi e Fatte, il focus dopo la chiusura dei dialoghi e il tempo utile per annullare. Provare entrambi i temi e testo al 200% su schermo piccolo. Il codice da solo non certifica contrasto, leggibilità o comportamento dei gesti.

## Prove, limiti e ordine di intervento

### Come sono state eseguite le verifiche

**Suite esistenti.** Compilazione diretta JVM con Kotlin 2.0.21, target 17, JUnit 4.13.2, coroutines 1.8.1 e SQLite JDBC 3.46.1.0, in un’area temporanea esterna al progetto. Primo gruppo di 19 classi con 242 test superati. Secondo gruppo con 5 test superati in `CategoryAccuracyAcceptanceTest` e `ResolutionDedupAuditTest`. Nessun fallimento nei due gruppi. Una delle cinque verifiche controlla la documentazione della metrica duplicati.

**Limite delle metriche.** Il test di categoria usa `ProductResolver` e `CategoryAssigner` su nomi e termini del catalogo, senza regole utente. Supera la soglia del 95% su quel corpus. Il percorso vocale usa invece `ResolveVoiceProductUseCase`. L’[audit 6.4](audit-6-4-privacy-performance.md) si riferisce a un altro catalogo e descrive un vecchio flusso vocale. Non trasferire quei risultati all’interazione odierna. Precisione e richiamo del resolver non misurano la deduplica reale della lista.

**Prova aggiuntiva riproducibile.** Per ciascun ID di `CANONICAL_PRODUCT` in ordine crescente, avviare una nuova sessione di `VoiceDialogEngine` senza marche utente e passare a `onUtterance` la frase “aggiungi ” seguita dal nome esatto. Usare l’asset con `CatalogQueries.SEARCH`, normalizzazione ed escape della query e unità di `ProductUnitResolver`. Confrontare l’ID selezionato o gli ID dei candidati del primo turno con quello iniziale.

| Esito del primo turno | Casi | Quota |
|---|---:|---:|
| Selezione diretta corretta | 714 | 80,0% |
| Atteso tra le alternative | 151 | 16,9% |
| Atteso assente dalle alternative | 26 | 2,9% |
| ID selezionato diverso | 1 | 0,1% |

Le percentuali sono arrotondate. Il primo turno rende disponibile il prodotto in 865 casi su 892. L’[allegato CSV](verifica-voce-dev.csv) riporta frase, ricerca, selezione e alternative. Questa misura non equivale né all’accuratezza del microfono né al completamento del dialogo.

**Controlli aggiuntivi.** Provati sul motore i dialoghi per pizza e prodotto sconosciuto. “Aggiungi la pizza” → “surgelata” → “due” → “Buitoni” → “salta” → “sì” raggiunge “Aggiunto”. “Burrata al tartufo” avvia il passaggio al manuale. Prove import con repository in memoria del progetto e prove SQL su copie isolate dell’asset. Nessuna installazione APK, esecuzione Compose, Robolectric o prova audio su telefono. I risultati JVM non certificano la migrazione Room sul dispositivo.

### Sequenza proposta per il rilascio

1. **Proteggere dati e consenso.** Chiudere 01, 03 e 04 con regressioni sulle scritture e una prova di aggiornamento da un database già popolato.
2. **Uniformare le decisioni.** Definire obbligatorietà della quantità, trattamento di Presi e identità delle varianti. Applicare gli stessi criteri a inserimento, storico e importazione. Correggere i casi 02 e 05–15 verificando nuovamente l’allegato.
3. **Completare l’accettazione.** Chiudere 16–17. Su Android 16 provare uso offline, microfono negato e servizio indisponibile, riavvio, rotazione, gesti, TalkBack e condivisione con le due pagine vuote o popolate. Ripetere su installazione aggiornata e nuova.
4. **Misurare il PRD §9.** Su almeno 200 casi rappresentativi verificare categoria ≥95%, precisione duplicati ≥98%, richiamo ≥95% e zero modifiche senza consenso. Misurare mediane manuale ≤15 s e vocale ≤10 s, correzioni vocali ≤15%, acquisti ritrovati ≥95% e leggibilità giudicata positiva da almeno il 90% degli utenti di prova. Queste metriche d’uso restano aperte.

### Casi da ripetere prima di chiudere l’analisi

| Scenario | Operazione | Risultato da verificare |
|---|---|---|
| Consenso | Con una pizza in lista proporne due e dire “non sommare”. | Rimane una pizza. Nessuna modifica ad attributi o stato. |
| Regole | Salvare “latte” per 531 e 533. Riaprire e disattivare la prima. | Due regole indipendenti. La seconda resta attiva. |
| Identità | Eliminare l’ultimo prodotto creato presente in lista e storico. Crearne un altro. | La vecchia voce conserva il nome e non risulta duplicata del nuovo prodotto. |
| Storico | Correggere il reparto senza memorizzarlo. Spuntare, concludere e riaggiungere. | Stesso L3 della voce acquistata. Nessuna nuova regola. |
| Scambio | Condividere due righe separate da 1 e 2 kg di Spaghetti. Importare nella lista vuota. | Due righe, salvo scelta esplicita di unione. Verificare anche la seconda importazione. |
| Import misto | Aggiungere al testo valido un blocco Da fare con solo ambito, poi uno valido. | Errore riferito al primo blocco vuoto. Nessuna scrittura di prodotti o azioni. |
| Uso quotidiano | Spuntare una voce e un’azione. Concludere solo la spesa e condividere. | L’azione resta in Fatte. Nessun elemento spuntato compare nel testo. |

**Decisione consigliata.** Tenere separate le correzioni che proteggono dati e consenso dalle scelte ancora da approvare su quantità, tassonomia e gestione di Presi. Le prime si possono avviare subito. Per le seconde, registrare in BMAD il comportamento scelto e un esempio verificabile prima di aggiornare le aspettative dei test.

## Stato dopo le correzioni su `dev`

La sezione precedente fotografa il codice a `ddd6135` e conserva le prove e i rilievi originali. Questo aggiornamento riporta gli interventi applicati successivamente sullo stesso branch.

| Rilievo | Stato corrente |
|---|---|
| 01 · Negazioni e conferme vocali | Corretto. Il parser rifiuta negazioni, alternative e risposte affermative con correzioni; aggiunta la conferma esplicita. |
| 02 · Nome vocale e plurali | Migliorato. Ricerca esatta prima del fallback e forme plurali comuni. Audit aggiornato: 791 selezioni dirette, 96 prodotti tra le scelte, 5 assenti su 892. |
| 03 · Regole duplicate | Corretto con migrazione a chiave unica espressione-prodotto e test della nuova struttura. |
| 04 · Identità dei prodotti eliminati | Corretto impedendo il riuso di ID ancora referenziati da lista, storico o regole. |
| 05 · Duplicati e “Presi” | Corretto il confronto per categoria e attributi; più corrispondenze compatibili non causano una scelta arbitraria. Le righe spuntate non si sommano; la sostituzione resta esplicita. La riaggiunta dallo storico segue ancora un percorso separato. |
| 06 · Regole fuori contesto | Corretto per lista e condivisione: si usa il L3 salvato sulla singola voce e non una regola trovata solo per prodotto. Restano da aggiornare `lastAppliedAt` all’applicazione effettiva e da esporre nell’interfaccia il ripristino della correzione. |
| 07 · Quantità omessa | Comportamento opzionale formalizzato nel PRD; una quantità assente resta distinta da zero. |
| 08 · Unità e attributi | Estesi flacone, pacco e barattolo come unità distinte; Buitoni e i campi attributo pertinenti sono gestiti nei percorsi previsti. |
| 09 · Copertura catalogo | Aperto. L’asset contiene 892 prodotti contro i 1.400 richiesti dal piano iniziale. Non ho aggiunto voci non curate per raggiungere il numero. |
| 10 · Varianti e plurali | Migliorata la ricerca dei plurali più comuni. Il catalogo mantiene alcune varianti nominate come prodotti canonici separati; servirà definire una migrazione e una regola di identità senza fondere le voci personali esistenti in modo distruttivo. |
| 11 · Storico e checkout | Corretto il salvataggio del L3 storico e la sua conservazione quando una categoria utente viene eliminata. Il comando di ripristino dopo checkout ora si chiama “Rimetti in lista”, perché lo storico dell’acquisto resta registrato. |
| 12 · Ordine dei reparti | Corretto secondo `sortOrder` in lista e condivisione. I prodotti restano alfabetici nel gruppo. |
| 13 · Righe ripetute importate | Corretto: ogni riga preesistente può essere aggiornata una volta sola; le nuove righe importate restano separate e mantengono il L3. |
| 14 · Precisione dello scambio | Corretto il mantenimento della quantità e dell’unità originali; quantità o unità esplicitamente invalide vengono rifiutate. |
| 15 · Blocchi `[DA FARE]` | Corretto il controllo per blocco, inclusi quelli contenenti solo intestazioni. |
| 16 · Ripristino azioni | Corretto il controllo duplicati durante il ripristino con mutazione transazionale. |
| 17 · Backup e dati locali | Configurati `allowBackup=false` ed esclusioni per backup e trasferimento. La verifica del comportamento su dispositivi Android reali resta da eseguire. |

### Verifica aggiornata

L’audit vocale rigenerato copre 892 prodotti: 791 (88,8%) sono selezionati correttamente al primo turno, 96 (10,8%) compaiono fra le opzioni e 5 (0,6%) restano fuori dalle scelte. Il prodotto atteso è quindi raggiungibile in 887 casi su 892 (99,4%) al primo turno, prima della conferma o del salvataggio. I dettagli aggiornati sono in [verifica-voce-dev.csv](verifica-voce-dev.csv).

Verifica finale: i 252 test del sottoinsieme JVM sono passati. `testDebugUnitTest assembleDebug` ha completato la suite Gradle di 800 test e generato l’APK debug. I due test end-to-end aggiornati sono stati ripetuti anche in modo selettivo prima della suite completa. Non sostituiscono le verifiche di accessibilità, backup e audio su dispositivo indicate sopra.
