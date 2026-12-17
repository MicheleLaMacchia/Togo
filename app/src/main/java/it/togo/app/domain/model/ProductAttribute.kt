package it.togo.app.domain.model

/**
 * Definisce quali attributi sono pertinenti per un Livello 3 del catalogo.
 *
 * Ogni L3 dichiara quali attributi supporta:
 * - Marca: dropdown con valori comuni + free text
 * - Variante: free text (es. integrale, biologico, senza lattosio)
 * - Conservazione: dropdown valori controllati (fresco, surgelato, sottovuoto, ecc.)
 */
data class ProductAttribute(
    val level3Id: Long,
    val hasBrand: Boolean = false,
    val hasVariant: Boolean = false,
    val hasCondition: Boolean = false,
) {
    /** Lista di valori controllati per la conservazione */
    val conditionOptions: List<String>
        get() = if (hasCondition) listOf(
            "fresco", "surgelato", "sottovuoto", "sottolio",
            "affettato", "macinato", "grattugiato", "pronto"
        ) else emptyList()

    /** Lista di valori comuni per la marca (selezionabili da tendina) */
    val brandSuggestions: List<String>
        get() = if (hasBrand) defaultBrands else emptyList()

    /** Verifica se almeno un attributo è supportato */
    val hasAnyAttribute: Boolean
        get() = hasBrand || hasVariant || hasCondition

    companion object {
        /**
         * Marche predefinite, presenti nell'app fin dal primo avvio.
         *
         * Non vengono salvate nel registro `USER_ATTRIBUTE`: le Impostazioni
         * mostrano solo le marche aggiunte dall'utente. La lista è pubblica
         * perché anche la migrazione e il repository dei suggerimenti devono
         * poterle riconoscere (e non registrarle).
         */
        val defaultBrands: List<String> = listOf(
            "Coop", "Conad", "Esselunga", "Carrefour", "Decathlon",
            "Findus", "Barilla", "Buitoni", "Ferrero", "Nestlé", "Danone",
            "Parmalat", "Galbani", "Santal", "Levissima", "San Benedetto"
        )

        /**
         * Factory per creare attributi in base al L3.
         * Regole di pertinenza:
         * - Freschi (latte, carne, pesce, verdura): conservazione + marca
         * - Secchi (pasta, riso, cereali): marca + variante
         * - Surgelati: conservazione + marca
         * - Bevande: marca + variante
         * - Non alimentari: marca + variante
         */
        fun forLevel3(level3Id: Long, level3Name: String): ProductAttribute {
            val lower = level3Name.lowercase()
            return when {
                // Pizze, focacce e basi fresche/surgelate: marca, variante e conservazione
                lower.contains("pizze e focacce") ||
                lower.contains("pizza e basi") ||
                lower.contains("impasti freschi per pizza") ||
                lower.contains("focacce") ->
                    ProductAttribute(
                        level3Id,
                        hasBrand = true,
                        hasVariant = true,
                        hasCondition = true,
                    )

                // Freschi / refrigerati / carni / pesce / ortofrutta fresca / surgelati:
                // conservazione + marca
                lower.contains("latte") || lower.contains("kefir") ||
                lower.contains("yogurt") || lower.contains("formagg") ||
                lower.contains("mozzarella") || lower.contains("ricotta") ||
                lower.contains("burro") || lower.contains("panna") ||
                lower.contains("uova") || lower.contains("albumi") ||
                lower.contains("carne") || lower.contains("carni") ||
                lower.contains("manzo") || lower.contains("vitello") ||
                lower.contains("maiale") || lower.contains("pollo") ||
                lower.contains("tacchino") || lower.contains("anatra") ||
                lower.contains("coniglio") || lower.contains("agnello") ||
                lower.contains("capretto") || lower.contains("selvaggina") ||
                lower.contains("equino") || lower.contains("frattaglie") ||
                lower.contains("hamburger") || lower.contains("salsicc") ||
                lower.contains("spiedini") || lower.contains("prosciutt") ||
                lower.contains("salami") || lower.contains("bresaola") ||
                lower.contains("mortadella") || lower.contains("pancetta") ||
                lower.contains("cotechino") || lower.contains("pesce") ||
                lower.contains("tonno") || lower.contains("salmone") ||
                lower.contains("merluzzo") || lower.contains("orata") ||
                lower.contains("cozze") || lower.contains("polpo") ||
                lower.contains("gamberi") || lower.contains("scampi") ||
                lower.contains("surimi") || lower.contains("ittici") ||
                lower.contains("frutta fresca") || lower.contains("mele") ||
                lower.contains("agrumi") || lower.contains("banane") ||
                lower.contains("frutti di bosco") || lower.contains("uva") ||
                lower.contains("meloni") || lower.contains("macedonie") ||
                lower.contains("ortagg") || lower.contains("verdura") ||
                lower.contains("verdure tagliate") || lower.contains("pomodor") ||
                lower.contains("insalate") || lower.contains("funghi") ||
                lower.contains("erbe aromatiche") || lower.contains("germogli") ||
                lower.contains("patate") || lower.contains("carote") ||
                lower.contains("cipolle") || lower.contains("finocchi") ||
                lower.contains("peperoni") || lower.contains("cetrioli") ||
                lower.contains("legumi freschi") || lower.contains("pasta fresca") ||
                lower.contains("gnocchi") || lower.contains("impasti freschi") ||
                lower.contains("gastronomia") || lower.contains("refrigerat") ||
                lower.contains("contorni cotti") || lower.contains("tramezzini") ||
                lower.contains("spalmabili freschi") || lower.contains("tofu") ||
                lower.contains("burger vegetali") || lower.contains("pasticceria fresca") ||
                lower.contains("surgelat") || lower.contains("gelat") ||
                lower.contains("sorbett") || lower.contains("snack e fritti") ||
                lower.contains("primi e pasta ripiena") || lower.contains("zuppe e piatti unici") ->
                    ProductAttribute(level3Id, hasBrand = true, hasCondition = true)

                // Secchi, dispensa e forno: marca + variante
                lower.contains("pane") || lower.contains("panini") ||
                lower.contains("piadine") || lower.contains("grissini") ||
                lower.contains("cornetti") || lower.contains("torte") ||
                lower.contains("merendine") || lower.contains("pasta") ||
                lower.contains("riso") || lower.contains("cereali") ||
                lower.contains("couscous") || lower.contains("polenta") ||
                lower.contains("noodles") || lower.contains("legumi") ||
                lower.contains("frutta a guscio") || lower.contains("frutta essiccata") ||
                lower.contains("semi alimentari") || lower.contains("farin") ||
                lower.contains("amidi") || lower.contains("lievit") ||
                lower.contains("preparati") || lower.contains("zucchero") ||
                lower.contains("spezie") || lower.contains("sale e pepe") ||
                lower.contains("miele") || lower.contains("marmellate") ||
                lower.contains("creme spalmabili") || lower.contains("cracker") ||
                lower.contains("patatine") || lower.contains("biscotti") ||
                lower.contains("cioccolato") || lower.contains("caramelle") ||
                lower.contains("barrette") || lower.contains("passate") ||
                lower.contains("zuppe e piatti pronti") || lower.contains("olive") ||
                lower.contains("sott'oli") || lower.contains("alghe") ||
                lower.contains("dietetici") ->
                    ProductAttribute(level3Id, hasBrand = true, hasVariant = true)

                // Bevande e caffè/tè: marca + variante
                lower.contains("acqua") || lower.contains("acque") ||
                lower.contains("bibite") || lower.contains("cola") ||
                lower.contains("aranciate") || lower.contains("tè e caffè") ||
                lower.contains("kombucha") || lower.contains("energy") ||
                lower.contains("isotoniche") || lower.contains("proteiche") ||
                lower.contains("bevande") || lower.contains("succhi") ||
                lower.contains("nettari") || lower.contains("spremute") ||
                lower.contains("smoothie") || lower.contains("toniche") ||
                lower.contains("ginger") || lower.contains("sciroppi") ||
                lower.contains("birr") || lower.contains("vini") ||
                lower.contains("vino") ||
                lower.contains("spumanti") || lower.contains("aperitivi") ||
                lower.contains("vermouth") || lower.contains("spritz") ||
                lower.contains("grappa") || lower.contains("gin") ||
                lower.contains("rum") || lower.contains("whisky") ||
                lower.contains("brandy") || lower.contains("tequila") ||
                lower.contains("amari") || lower.contains("liquori") ||
                lower.contains("distillati") || lower.contains("caffè") ||
                lower.contains("capsule e cialde") || lower.contains("tè") ||
                lower.contains("infusi") || lower.contains("cacao") ->
                    ProductAttribute(level3Id, hasBrand = true, hasVariant = true)

                // Condimenti: marca + variante
                lower.contains("salse") || lower.contains("sughi") ||
                lower.contains("condimenti") || lower.contains("brodi") ||
                lower == "oli" || lower.contains("oli vegetali") ||
                lower.contains("aceti") ->
                    ProductAttribute(level3Id, hasBrand = true, hasVariant = true)

                // Non alimentari: marca + variante
                lower.contains("pulizia") || lower.contains("detersivi") ||
                lower.contains("bucato") || lower.contains("ammorbidenti") ||
                lower.contains("smacchiatori") || lower.contains("sgrassatori") ||
                lower.contains("anticalcare") || lower.contains("spugne") ||
                lower.contains("carta") || lower.contains("sacchi") ||
                lower.contains("igiene") || lower.contains("shampoo") ||
                lower.contains("bagnoschiuma") || lower.contains("deodoranti") ||
                lower.contains("dentifrici") || lower.contains("collutori") ||
                lower.contains("spazzolini") || lower.contains("cosmetica") ||
                lower.contains("creme") || lower.contains("rasoi") ||
                lower.contains("casa") || lower.contains("animali") ||
                lower.contains("cancelleria") || lower.contains("salute") ||
                lower.contains("pannolini") || lower.contains("salviette") ->
                    ProductAttribute(level3Id, hasBrand = true, hasVariant = true)

                // Default: solo marca
                else -> ProductAttribute(level3Id, hasBrand = true)
            }
        }
    }
}
