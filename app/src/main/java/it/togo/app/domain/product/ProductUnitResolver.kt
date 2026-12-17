package it.togo.app.domain.product

import it.togo.app.domain.model.CanonicalProduct
import it.togo.app.domain.model.StandardUnit
import java.text.Normalizer
import java.util.Locale

/**
 * Risolve le unità di misura compatibili con un prodotto canonico.
 *
 * La tassonomia del catalogo è il segnale principale: il Livello 2 identifica
 * la famiglia merceologica (es. "Pasta e riso" -> kg/g), mentre alcuni
 * Livelli 3 hanno esigenze diverse dal resto della famiglia (es. "Yogurt"
 * dentro "Latte e yogurt" -> g, "Oli" dentro "Oli e condimenti" -> L).
 *
 * Il nome del prodotto è usato solo come fallback per i prodotti creati
 * dall'utente in categorie non ancora riconosciute o per i repository fake
 * dei test. In assenza di informazioni la scelta resta [StandardUnit.PIECE],
 * così non si perde il comportamento precedente.
 *
 * L'ordine della lista è significativo: il primo elemento è l'unità
 * proposta di default quando si seleziona il prodotto.
 */
object ProductUnitResolver {

    private val weightBulk = listOf(
        StandardUnit.KILOGRAM,
        StandardUnit.GRAM,
        StandardUnit.PACKAGE,
        StandardUnit.PIECE,
    )

    private val weightSmall = listOf(
        StandardUnit.GRAM,
        StandardUnit.KILOGRAM,
        StandardUnit.PACKAGE,
        StandardUnit.PIECE,
    )

    private val volume = listOf(
        StandardUnit.LITER,
        StandardUnit.MILLILITER,
        StandardUnit.BOTTLE,
        StandardUnit.PACKAGE,
        StandardUnit.PIECE,
    )

    private val volumeBottle = listOf(
        StandardUnit.BOTTLE,
        StandardUnit.LITER,
        StandardUnit.MILLILITER,
        StandardUnit.PIECE,
    )

    private val volumeCan = listOf(
        StandardUnit.BOTTLE,
        StandardUnit.CAN,
        StandardUnit.LITER,
        StandardUnit.MILLILITER,
        StandardUnit.PACKAGE,
        StandardUnit.PIECE,
    )

    private val pieces = listOf(
        StandardUnit.PIECE,
        StandardUnit.PACKAGE,
    )

    private val jars = listOf(
        StandardUnit.JAR,
        StandardUnit.GRAM,
        StandardUnit.KILOGRAM,
        StandardUnit.PACKAGE,
        StandardUnit.PIECE,
    )

    private val cans = listOf(
        StandardUnit.CAN,
        StandardUnit.GRAM,
        StandardUnit.KILOGRAM,
        StandardUnit.JAR,
        StandardUnit.PACKAGE,
        StandardUnit.PIECE,
    )

    private val boxes = listOf(
        StandardUnit.PIECE,
        StandardUnit.PACKAGE,
        StandardUnit.BOX,
    )

    private val rolls = listOf(
        StandardUnit.ROLL,
        StandardUnit.PACKAGE,
        StandardUnit.PIECE,
    )

    private val volumeSmall = listOf(
        StandardUnit.MILLILITER,
        StandardUnit.LITER,
        StandardUnit.PACKAGE,
        StandardUnit.PIECE,
    )

    private val cleaning = listOf(
        StandardUnit.LITER,
        StandardUnit.MILLILITER,
        StandardUnit.GRAM,
        StandardUnit.KILOGRAM,
        StandardUnit.PIECE,
        StandardUnit.PACKAGE,
        StandardUnit.FLACON,
    )

    private val dental = listOf(
        StandardUnit.PIECE,
        StandardUnit.GRAM,
        StandardUnit.PACKAGE,
    )

    private val bodyCare = listOf(
        StandardUnit.MILLILITER,
        StandardUnit.LITER,
        StandardUnit.GRAM,
        StandardUnit.PIECE,
        StandardUnit.PACKAGE,
        StandardUnit.FLACON,
    )

    private val hairCare = listOf(
        StandardUnit.MILLILITER,
        StandardUnit.LITER,
        StandardUnit.PIECE,
        StandardUnit.PACKAGE,
        StandardUnit.FLACON,
    )

    private val shaving = listOf(
        StandardUnit.PIECE,
        StandardUnit.GRAM,
        StandardUnit.PACKAGE,
    )

    /**
     * Unità compatibili per [product], con l'unità consigliata in prima posizione.
     * La lista non è mai vuota.
     */
    fun forProduct(product: CanonicalProduct): List<StandardUnit> {
        val units = resolve(
            level1Name = product.level1Name,
            level2Name = product.level2Name,
            level3Name = product.level3Name,
            productName = product.name,
        )
        return units + buildList {
            if (StandardUnit.PACKAGE in units) add(StandardUnit.PACK)
            if (StandardUnit.JAR in units) add(StandardUnit.BARATTOLO)
        }
    }

    internal fun resolve(
        level1Name: String?,
        level2Name: String?,
        level3Name: String?,
        productName: String,
    ): List<StandardUnit> {
        val level1 = normalize(level1Name)
        val level2 = normalize(level2Name)
        val level3 = normalize(level3Name)
        val name = normalize(productName)

        // 1. Eccezioni puntuali dentro una famiglia merceologica.
        when (level3) {
            "uova", "uova fresche" -> return pieces
            "latte fresco", "alternative vegetali" -> return volume
            "yogurt", "yogurt speciali" -> return weightSmall
            "frutta secca", "verdura confezionata" -> return weightSmall
            "oli", "aceti" -> return volumeBottle
            "sale e spezie" -> return weightSmall
            "pesce in scatola" -> return cans
            "pesce affumicato" -> return weightSmall
            "sott'oli e sottaceti" -> return jars
            "cucina monouso" -> return listOf(
                StandardUnit.PIECE,
                StandardUnit.PACKAGE,
                StandardUnit.ROLL,
                StandardUnit.BOX,
            )
            "illuminazione e batterie", "piccola ferramenta" -> return boxes
            "igiene dentale" -> return listOf(
                StandardUnit.PIECE,
                StandardUnit.GRAM,
                StandardUnit.PACKAGE,
            )
            "cura del corpo" -> return listOf(
                StandardUnit.MILLILITER,
                StandardUnit.LITER,
                StandardUnit.GRAM,
                StandardUnit.PIECE,
                StandardUnit.PACKAGE,
            )
            "cura dei capelli" -> return listOf(
                StandardUnit.MILLILITER,
                StandardUnit.LITER,
                StandardUnit.PIECE,
                StandardUnit.PACKAGE,
            )
            "rasatura e depilazione" -> return listOf(
                StandardUnit.PIECE,
                StandardUnit.GRAM,
                StandardUnit.PACKAGE,
            )
            "pannolini e salviette" -> return pieces
            "cura bambini" -> return listOf(
                StandardUnit.MILLILITER,
                StandardUnit.LITER,
                StandardUnit.GRAM,
                StandardUnit.PIECE,
                StandardUnit.PACKAGE,
            )
            "alimentazione animali" -> return weightSmall
            "cura e giochi animali" -> return pieces

            // Tassonomia corrente del catalogo (Livello 3).
            "erbe aromatiche fresche", "germogli e microverdure",
            "pane a fette e da toast", "pesce affumicato e marinato",
            "pesce salato ed essiccato", "uova di pesce",
            "surimi e preparati ittici freschi",
            "latte in polvere e condensato", "yogurt e skyr",
            "alternative vegetali a yogurt e formaggi", "lieviti e agenti lievitanti",
            "sale e pepe", "spezie, erbe secche e miscele", "brodi, dadi e fondi",
            "caffe in grani e macinato", "caffe solubile, orzo e succedanei",
            "cacao e preparati per bevande calde", "polveri per bevande fredde",
            "alimentari da classificare" -> return weightSmall

            "panini e rosette", "piadine, tortillas e pani piatti",
            "budini e dessert refrigerati", "uova in guscio",
            "panini, tramezzini e snack freschi", "stoviglie e vaschette monouso",
            "spazzolini e testine", "filo e scovolini", "salviette e fazzoletti personali",
            "protezioni mestruali", "spazzole e accessori capelli", "capsule e cialde" -> return pieces

            "pizze e focacce" -> return listOf(
                StandardUnit.PIECE,
                StandardUnit.PACKAGE,
                StandardUnit.GRAM,
            )

            "latte uht", "kefir e latte fermentato" -> return volume
            "panna da cucina e da montare", "albumi, tuorli e uova liquide" -> return volumeSmall
            "energy drink" -> return volumeCan
            "oli vegetali", "aceti e glasse" -> return volumeBottle
            "carni in scatola e pate", "pesce in scatola o in vaso",
            "umido cane", "umido gatto" -> return cans
            "verdure conservate, sott'oli e sottaceti", "olive e capperi",
            "confetture e marmellate", "miele e sciroppi dolcificanti", "creme spalmabili",
            "salse fredde e dressing", "sughi, pesti e salse da cucina",
            "condimenti e ingredienti fermentati", "omogeneizzati e pappe" -> return jars
            "carta igienica", "sacchi rifiuti e riciclo",
            "carta forno, alluminio e pellicola" -> return rolls
            "carta da cucina, fazzoletti e tovaglioli" -> return listOf(
                StandardUnit.ROLL,
                StandardUnit.PACKAGE,
                StandardUnit.PIECE,
            )
            "ghiaccio alimentare", "lettiere e substrati", "terricci e fertilizzanti",
            "carbone e accendifuoco" -> return weightBulk
            "lubrificanti e liquidi veicoli", "cura e pulizia veicoli" -> return volume
            "vernici e accessori" -> return listOf(
                StandardUnit.LITER,
                StandardUnit.MILLILITER,
                StandardUnit.CAN,
                StandardUnit.PIECE,
            )
            "te e tisane" -> return listOf(
                StandardUnit.PACKAGE,
                StandardUnit.PIECE,
                StandardUnit.GRAM,
            )
            "latte per l'infanzia", "merende per l'infanzia" -> return weightSmall
            "detergenti e creme bimbo" -> return listOf(
                StandardUnit.MILLILITER,
                StandardUnit.LITER,
                StandardUnit.GRAM,
                StandardUnit.PIECE,
                StandardUnit.PACKAGE,
            )
        }

        // 2. Famiglia merceologica (Livello 2).
        when (level2) {
            "frutta", "verdura", "erbe e contorni", "pane",
            "carne bovina", "carne suina", "pollame", "salumi freschi",
            "pesce fresco", "crostacei e molluschi", "pasta e riso" -> return weightBulk

            "panificati", "dolci da forno" -> return pieces

            "pesce confezionato", "formaggi", "burro e panna", "surgelati",
            "snack e cracker", "dolci e cioccolato", "caffe e te",
            "legumi e farine" -> return weightSmall

            "acqua e minerali", "succhi e nettari" -> return volume
            "bibite" -> return volume
            "birra" -> return volumeCan
            "vino" -> return volumeBottle
            "latte e yogurt" -> return volume

            "oli e condimenti" -> return weightSmall
            "conserve" -> return cans
            "salse e pesti" -> return jars

            "igiene persona" -> return listOf(
                StandardUnit.PIECE,
                StandardUnit.MILLILITER,
                StandardUnit.LITER,
                StandardUnit.GRAM,
                StandardUnit.PACKAGE,
            )
            "pulizia e lavatrice" -> return listOf(
                StandardUnit.LITER,
                StandardUnit.MILLILITER,
                StandardUnit.GRAM,
                StandardUnit.KILOGRAM,
                StandardUnit.PIECE,
                StandardUnit.PACKAGE,
            )
            "cura della casa" -> return boxes + StandardUnit.ROLL
            "cartoleria" -> return boxes
            "articoli per animali" -> return weightSmall
            "bambini e neonati" -> return pieces + listOf(
                StandardUnit.MILLILITER,
                StandardUnit.LITER,
                StandardUnit.GRAM,
            )

            // Famiglie usate dai test o da tassonomie locali.
            "bevande" -> return volume
            "cereali" -> return weightSmall

            // Tassonomia corrente del catalogo (Livello 2).
            "frutta fresca", "ortaggi freschi", "funghi, erbe e germogli",
            "bovino e vitello", "suino", "pollame e coniglio",
            "ovino, caprino e altre carni", "macinati e preparati",
            "molluschi e crostacei", "pane e panini",
            "pasta, riso e cereali", "farine, lieviti e preparati" -> return weightBulk

            "ortofrutta pronta", "salumi e carni trasformate", "pesce lavorato e conservato",
            "burro, panna e alternative", "pasta fresca e impasti",
            "gastronomia e piatti freschi", "proteine vegetali",
            "frutta e verdura surgelate", "carne e pesce surgelati",
            "pronti e impasti surgelati", "gelati e ghiaccio",
            "legumi, frutta secca e semi", "colazione e dolcificanti", "snack e dolci",
            "ingredienti e prodotti speciali", "oli, condimenti e salse",
            "caffe, te e bevande da preparare" -> return weightSmall

            "pizza e forno salato", "pasticceria e forno dolce", "uova" -> return pieces
            "latte, yogurt e dessert" -> return volume
            "conserve e piatti pronti" -> return cans

            "acque", "succhi e nettari", "bibite analcoliche", "sport ed energia",
            "bevande vegetali", "miscelatori e sciroppi" -> return volume
            "birre" -> return volumeCan
            "vini e spumanti", "aperitivi e cocktail alcolici",
            "distillati e liquori" -> return volumeBottle

            "bucato", "piatti e lavastoviglie", "detergenza casa" -> return cleaning
            "accessori per pulire", "profumazione e protezione",
            "stenditura e cura degli indumenti", "carta, rifiuti e monouso" -> return pieces

            "igiene orale" -> return dental
            "corpo e igiene personale", "viso, pelle e cosmetica" -> return bodyCare
            "capelli" -> return hairCare
            "rasatura e depilazione" -> return shaving
            "alimenti per cani", "alimenti per gatti", "alimenti altri animali" -> return weightSmall

            "cottura", "preparazione", "tavola e servizio", "conservazione e trasporto",
            "piccoli elettrodomestici da cucina",
            "arredo e organizzazione", "tessili casa", "decorazione",
            "bagno e accessori", "elettrodomestici casa",
            "medicazione e protezione", "misurazione e supporti",
            "farmacia e integrazione", "cura e assistenza",
            "cambio e bagno", "alimentazione", "riposo e passeggio",
            "igiene e cura animali", "accessori animali",
            "utensili e minuteria", "riparazione e finiture",
            "elettricita, luce e idraulica", "giardino e balcone", "esterno e barbecue",
            "telefonia e informatica", "audio, video e fotografia", "stampa e materiali ufficio",
            "abbigliamento", "calzature e accessori indossabili",
            "sport e fitness", "viaggio e attivita all'aperto", "auto, moto e bici",
            "giochi e hobby", "lettura e supporti", "feste e regalo" -> return pieces

            "scrittura e disegno", "carta e organizzazione",
            "materiali scolastici e creativi" -> return boxes
        }

        // 3. I Livelli 1 non alimentari precedono le keyword alimentari (es. "Caffettiera").
        when (level1) {
            "non alimentare", "pulizia e consumabili casa", "cucina e tavola",
            "casa e arredamento", "igiene e cura della persona", "salute e benessere",
            "infanzia", "animali", "ferramenta, manutenzione e giardino",
            "elettronica e ufficio", "cartoleria, scuola e creativita",
            "abbigliamento e accessori", "sport, viaggi e mobilita",
            "giochi, cultura, feste e regali" -> return pieces
        }

        // 4. Keyword sul nome, utili per user-defined o tassonomie parziali, con
        //    precedenza rispetto al solo Livello 1 alimentare generico.
        when {
            name.contains("bottiglia") -> return volumeBottle
            name.contains("barattolo") || name.contains("vasetto") -> return jars
            name.contains("lattina") -> return cans
            name.contains("scatola") || name.contains("confezione") -> return boxes
            name.contains("rotolo") || name.contains("carta igienica") -> return rolls

            containsAny(name, weightKeywords) -> return weightSmall
            containsAny(name, volumeKeywords) -> return volume
            containsAny(name, pieceKeywords) -> return pieces
        }

        // 5. Ripiego sul Livello 1 alimentare quando L2/L3 e keyword non corrispondono.
        when (level1) {
            "ortofrutta", "panetteria", "carne", "pesce",
            "carne e salumi", "pesce e frutti di mare" -> return weightBulk
            "bevande" -> return volume
            "banco frigo", "dispensa", "latte, uova e gastronomia", "surgelati" -> return weightSmall
            "pane, pizza e pasticceria", "altri acquisti" -> return pieces
        }

        return listOf(StandardUnit.PIECE)
    }

    private val weightKeywords = listOf(
        "pane", "pasta", "spaghetti", "penne", "fusilli", "rigatoni", "farfalle",
        "orecchiette", "tagliatelle", "lasagne", "gnocchi", "riso", "farina",
        "carne", "manzo", "maiale", "pollo", "tacchino", "bistecca", "prosciutto",
        "salame", "pesce", "salmone", "tonno", "sgombro", "sardine", "merluzzo",
        "formaggio", "mozzarella", "parmigiano", "grana", "pecorino", "ricotta",
        "yogurt", "burro", "panna", "mela", "pera", "banana", "arancia", "limone",
        "kiwi", "fragola", "pomodoro", "patata", "cipolla", "zucca", "carota",
        "zucchina", "peperone", "melanzana", "insalata", "zucchero", "sale",
        "caffe", "biscotti", "cioccolato", "mandorle", "noci", "nocciole",
        "legumi", "fagioli", "ceci", "lenticchie", "farro", "orzo",
    )

    private val volumeKeywords = listOf(
        "latte", "acqua", "succo", "spremuta", "nettare", "olio", "aceto",
        "vino", "birra", "bibita", "cola", "aranciata", "limonata", "te freddo",
        "detersivo", "ammorbidente", "candeggina", "sgrassatore", "shampoo",
        "bagnoschiuma", "gel doccia", "collutorio", "crema solare", "lozione",
        "sapone liquido",
    )

    private val pieceKeywords = listOf(
        "uova", "uovo", "pannolino", "salviette", "spazzolino", "batterie",
        "lampadine", "candele", "guanti", "sacchi", "fazzoletti", "tovaglioli",
        "piatti", "bicchieri", "posate",
    )

    private fun containsAny(value: String, keywords: List<String>): Boolean =
        keywords.any { value.contains(it) }

    private fun normalize(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val decomposed = Normalizer.normalize(
            raw.trim().lowercase(Locale.ROOT),
            Normalizer.Form.NFKD,
        )
        return buildString(decomposed.length) {
            for (ch in decomposed) {
                val type = Character.getType(ch)
                if (type != Character.NON_SPACING_MARK.toInt() &&
                    type != Character.COMBINING_SPACING_MARK.toInt() &&
                    type != Character.ENCLOSING_MARK.toInt()
                ) {
                    append(ch)
                }
            }
        }
    }
}
