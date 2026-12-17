package it.togo.app.domain.product

import it.togo.app.domain.model.StandardUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProductUnitResolverTest {

    @Test
    fun `pasta e carne usano kg come default e offrono grammi e confezione`() {
        val pasta = product(
            name = "Spaghetti n. 5",
            level1 = "Dispensa",
            level2 = "Pasta e riso",
            level3 = "Pasta secca",
        )
        val carne = product(
            name = "Macinato di manzo",
            level1 = "Carne",
            level2 = "Carne bovina",
            level3 = "Carne bovina macinata",
        )

        assertEquals(
            listOf(StandardUnit.KILOGRAM, StandardUnit.GRAM, StandardUnit.PACKAGE, StandardUnit.PIECE, StandardUnit.PACK),
            pasta,
        )
        assertEquals(
            listOf(StandardUnit.KILOGRAM, StandardUnit.GRAM, StandardUnit.PACKAGE, StandardUnit.PIECE, StandardUnit.PACK),
            carne,
        )
    }

    @Test
    fun `latte e bibite usano litri come default`() {
        val latte = product("Latte intero", "Banco Frigo", "Latte e yogurt", "Latte fresco")
        val succo = product("Succo d'arancia", "Bevande", "Succhi e nettari", "Succhi di frutta")

        assertEquals(StandardUnit.LITER, latte.first())
        assertTrue(latte.contains(StandardUnit.MILLILITER))
        assertTrue(latte.contains(StandardUnit.PIECE))

        assertEquals(StandardUnit.LITER, succo.first())
        assertTrue(succo.contains(StandardUnit.BOTTLE))
    }

    @Test
    fun `vino e birra propongono la bottiglia come default`() {
        val vino = product("Chianti", "Bevande", "Vino", "Vino rosso")
        val birra = product("Birra chiara", "Bevande", "Birra", "Birra chiara")

        assertEquals(StandardUnit.BOTTLE, vino.first())
        assertTrue(vino.contains(StandardUnit.LITER))

        assertEquals(StandardUnit.BOTTLE, birra.first())
        assertTrue(birra.contains(StandardUnit.CAN))
    }

    @Test
    fun `uova usano pezzi e confezione`() {
        val uova = product("Uova fresche", "Banco Frigo", "Uova", "Uova fresche")

        assertEquals(listOf(StandardUnit.PIECE, StandardUnit.PACKAGE, StandardUnit.PACK), uova)
    }

    @Test
    fun `yogurt usa grammi mentre il latte della stessa famiglia usa litri`() {
        val yogurt = product("Yogurt bianco", "Banco Frigo", "Latte e yogurt", "Yogurt")
        val latte = product("Latte parzialmente scremato", "Banco Frigo", "Latte e yogurt", "Latte fresco")

        assertEquals(StandardUnit.GRAM, yogurt.first())
        assertEquals(StandardUnit.LITER, latte.first())
    }

    @Test
    fun `oli usano bottiglie e litri, sale usa grammi`() {
        val olio = product("Olio extravergine", "Dispensa", "Oli e condimenti", "Oli")
        val sale = product("Sale fino", "Dispensa", "Oli e condimenti", "Sale e spezie")

        assertEquals(StandardUnit.BOTTLE, olio.first())
        assertTrue(olio.contains(StandardUnit.LITER))
        assertEquals(StandardUnit.GRAM, sale.first())
    }

    @Test
    fun `barattoli e scatolette espongono le unita di confezionamento corrette`() {
        val conserve = product("Pomodori pelati", "Dispensa", "Conserve", "Conserve di pomodoro")
        val salse = product("Pesto alla genovese", "Dispensa", "Salse e pesti", "Salse pronte")

        assertTrue(conserve.contains(StandardUnit.CAN))
        assertTrue(conserve.contains(StandardUnit.JAR))
        assertTrue(conserve.contains(StandardUnit.BARATTOLO))
        assertTrue(salse.contains(StandardUnit.JAR))
    }

    @Test
    fun `un livello 3 user-defined eredita la famiglia merceologica`() {
        val prodotto = product(
            name = "Fusilli bio",
            level1 = "Dispensa",
            level2 = "Pasta e riso",
            level3 = "Pasta bio",
        )

        assertEquals(StandardUnit.KILOGRAM, prodotto.first())
        assertTrue(prodotto.contains(StandardUnit.GRAM))
    }

    @Test
    fun `senza tassonomia il nome del prodotto fornisce un fallback utile`() {
        val latte = product(name = "Latte di avena", level1 = null, level2 = null, level3 = null)
        val detersivo = product(name = "Detersivo piatti", level1 = null, level2 = null, level3 = null)
        val sconosciuto = product(name = "Prodotto misterioso", level1 = null, level2 = null, level3 = null)

        assertEquals(StandardUnit.LITER, latte.first())
        assertEquals(StandardUnit.LITER, detersivo.first())
        assertEquals(listOf(StandardUnit.PIECE), sconosciuto)
    }

    @Test
    fun `un nome con contenitore non viene confuso con il contenuto liquido`() {
        val barattolo = product(
            name = "Barattolo di pomodori",
            level1 = null,
            level2 = null,
            level3 = null,
        )

        assertTrue(barattolo.contains(StandardUnit.JAR))
        assertTrue(barattolo.contains(StandardUnit.BARATTOLO))
        assertEquals(StandardUnit.JAR, barattolo.first())
    }

    @Test
    fun `tassonomia corrente - yogurt e bistecca usano unita di peso`() {
        val yogurt = product(
            "Crema di Yogurt",
            "Latte, uova e gastronomia",
            "Latte, yogurt e dessert",
            "Yogurt e skyr",
        )
        val bistecca = product(
            "Bistecca",
            "Carne e salumi",
            "Bovino e vitello",
            "Tagli di manzo",
        )

        assertEquals(StandardUnit.GRAM, yogurt.first())
        assertEquals(StandardUnit.KILOGRAM, bistecca.first())
        assertTrue(yogurt.contains(StandardUnit.PIECE))
        assertTrue(bistecca.contains(StandardUnit.PIECE))
    }

    @Test
    fun `tassonomia corrente - il caffe in grani usa il peso e non i litri`() {
        val caffe = product(
            "Caffè",
            "Bevande",
            "Caffè, tè e bevande da preparare",
            "Caffè in grani e macinato",
        )

        assertEquals(StandardUnit.GRAM, caffe.first())
        assertFalse(caffe.contains(StandardUnit.LITER))
    }

    @Test
    fun `tassonomia corrente - bevande e pasta usano le unita attese`() {
        val acqua = product("Acqua", "Bevande", "Acque", "Acqua naturale")
        val vino = product("Chianti", "Bevande", "Vini e spumanti", "Vini rossi")
        val birra = product("Lager", "Bevande", "Birre", "Lager e pils")
        val pasta = product("Penne", "Dispensa", "Pasta, riso e cereali", "Pasta secca")
        val mele = product("Mela Golden", "Ortofrutta", "Frutta fresca", "Mele e pere")
        val latte = product("Latte", "Latte, uova e gastronomia", "Latte, yogurt e dessert", "Latte fresco")

        assertEquals(StandardUnit.LITER, acqua.first())
        assertEquals(StandardUnit.BOTTLE, vino.first())
        assertTrue(birra.contains(StandardUnit.CAN))
        assertEquals(StandardUnit.KILOGRAM, pasta.first())
        assertEquals(StandardUnit.KILOGRAM, mele.first())
        assertEquals(StandardUnit.LITER, latte.first())
    }

    @Test
    fun `tassonomia corrente - i prodotti non alimentari restano a pezzi senza keyword del nome`() {
        val macchinaCaffe = product(
            "Moka",
            "Cucina e tavola",
            "Piccoli elettrodomestici da cucina",
            "Caffettiere e macchine da caffè",
        )
        val macchinaConParolaCaffe = product(
            "Macchina da caffè",
            "Cucina e tavola",
            "Piccoli elettrodomestici da cucina",
            "Caffettiere e macchine da caffè",
        )

        assertEquals(listOf(StandardUnit.PIECE, StandardUnit.PACKAGE, StandardUnit.PACK), macchinaCaffe)
        assertEquals(listOf(StandardUnit.PIECE, StandardUnit.PACKAGE, StandardUnit.PACK), macchinaConParolaCaffe)
    }

    @Test
    fun `con L2 e L3 sconosciuti le keyword del nome battono il L1 alimentare generico`() {
        val caffeCustom = product(
            "Caffè artigianale",
            "Bevande",
            null,
            null,
        )

        assertEquals(StandardUnit.GRAM, caffeCustom.first())
    }

    @Test
    fun `forLevel3 su formaggi stagionati abilita la conservazione`() {
        val attrs = it.togo.app.domain.model.ProductAttribute.forLevel3(
            89L,
            "Formaggi stagionati e da grattugia",
        )

        assertTrue(attrs.hasCondition)
        assertTrue(attrs.hasBrand)
    }

    @Test
    fun `pizze e focacce propongono PIECE, PACKAGE e GRAM e abilitano attributi completi`() {
        val units = product(
            "Pizza Surgelata",
            "Surgelati",
            "Pronti e impasti surgelati",
            "Pizze e focacce",
        )
        assertEquals(
            listOf(StandardUnit.PIECE, StandardUnit.PACKAGE, StandardUnit.GRAM, StandardUnit.PACK),
            units,
        )

        val pizzaAttrs = it.togo.app.domain.model.ProductAttribute.forLevel3(10L, "Pizze e focacce")
        assertTrue(pizzaAttrs.hasBrand)
        assertTrue(pizzaAttrs.hasVariant)
        assertTrue(pizzaAttrs.hasCondition)
    }

    @Test
    fun `formattazione domain quantityLabel espone italiano coerente`() {
        assertEquals("2 pezzi", it.togo.app.domain.model.quantityLabel(2.0, StandardUnit.PIECE))
        assertEquals("1 vasetto", it.togo.app.domain.model.quantityLabel(1.0, StandardUnit.JAR))
        assertEquals("1,5 chilogrammi", it.togo.app.domain.model.quantityLabel(1.5, StandardUnit.KILOGRAM))
    }

    private fun product(
        name: String,
        level1: String?,
        level2: String?,
        level3: String?,
    ): List<StandardUnit> = ProductUnitResolver.forProduct(
        it.togo.app.domain.model.CanonicalProduct(
            id = 1L,
            name = name,
            level3Id = 1L,
            level1Name = level1,
            level2Name = level2,
            level3Name = level3,
        ),
    )
}
