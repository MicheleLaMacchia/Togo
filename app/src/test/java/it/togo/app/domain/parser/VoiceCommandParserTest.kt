package it.togo.app.domain.parser

import it.togo.app.domain.model.StandardUnit
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/**
 * Test JVM per VoiceCommandParser.
 * Verifica estrazione prodotto, quantità, unità, categoria da testo grezzo.
 */
class VoiceCommandParserTest {

    private lateinit var parser: VoiceCommandParser

    @Test
    fun `riconosce due flaconi di shampoo`() {
        val result = parser.parse("aggiungi due flaconi di shampoo")
        assertEquals("shampoo", result.productName)
        assertEquals(2.0, result.quantity!!, 0.0)
        assertEquals(StandardUnit.FLACON, result.unit)
    }

    @Test
    fun `riconosce Buitoni anche al primo utilizzo`() {
        val result = parser.parse("metti due confezioni di pizza surgelata Buitoni")
        assertEquals("Buitoni", result.brand)
        assertEquals(StandardUnit.PACKAGE, result.unit)
        assertTrue(result.productName.contains("pizza"))
    }

    @Before
    fun setup() {
        parser = VoiceCommandParser()
    }

    // --- Comando semplice ---

    @Test
    fun `comando semplice solo prodotto`() {
        val result = parser.parse("latte")

        assertEquals("latte", result.productName)
        assertNull(result.quantity)
        assertNull(result.unit)
        assertEquals(0.8, result.confidence, 0.001)
        assertTrue(result.isValid)
    }

    @Test
    fun `comando con accento preservato`() {
        val result = parser.parse("caffè")

        assertEquals("caffè", result.productName)
        assertTrue(result.confidence > 0)
    }

    // --- Quantità numerica ---

    @Test
    fun `quantità intera`() {
        val result = parser.parse("2 latte")

        assertEquals("latte", result.productName)
        assertEquals(2.0, result.quantity!!, 0.001)
        assertNull(result.unit)
        assertTrue(result.needsClarification)
        assertEquals(0.9, result.confidence, 0.001)
    }

    @Test
    fun `quantità decimale con virgola`() {
        val result = parser.parse("1,5 kg di riso")

        assertEquals("riso", result.productName)
        assertEquals(1.5, result.quantity!!, 0.001)
        assertEquals(StandardUnit.KILOGRAM, result.unit)
    }

    @Test
    fun `quantità decimale con punto`() {
        val result = parser.parse("1.5 kg di riso")

        assertEquals("riso", result.productName)
        assertEquals(1.5, result.quantity!!, 0.001)
        assertEquals(StandardUnit.KILOGRAM, result.unit)
    }

    // --- Quantità parole italiane ---

    @Test
    fun `quantità mezzo`() {
        val result = parser.parse("mezzo chilo di caffè")

        assertEquals("caffè", result.productName)
        assertEquals(0.5, result.quantity!!, 0.001)
        assertEquals(StandardUnit.KILOGRAM, result.unit)
    }

    @Test
    fun `quantità un`() {
        val result = parser.parse("un litro di latte")

        assertEquals("latte", result.productName)
        assertEquals(1.0, result.quantity!!, 0.001)
        assertEquals(StandardUnit.LITER, result.unit)
    }

    @Test
    fun `quantità due`() {
        val result = parser.parse("due mele")

        assertEquals("mele", result.productName)
        assertEquals(2.0, result.quantity!!, 0.001)
    }

    @Test
    fun `parola numerica in prodotto non estrae quantità`() {
        // "funghi" contiene "un" ma con word boundary non deve matchare
        val result = parser.parse("funghi")

        assertEquals("funghi", result.productName)
        assertNull(result.quantity)
    }

    @Test
    fun `prosciutto non estrae otto`() {
        // "prosciutto" contiene "otto" ma con word boundary non deve matchare
        val result = parser.parse("prosciutto")

        assertEquals("prosciutto", result.productName)
        assertNull(result.quantity)
    }

    // --- Unità ---

    @Test
    fun `unità litro`() {
        val result = parser.parse("2 litri di latte")

        assertEquals(StandardUnit.LITER, result.unit)
        assertEquals(1.0, result.confidence, 0.001)
    }

    @Test
    fun `unità chilogrammo`() {
        val result = parser.parse("1 kg di riso")

        assertEquals(StandardUnit.KILOGRAM, result.unit)
    }

    @Test
    fun `unità millilitro`() {
        val result = parser.parse("500 ml di latte")

        assertEquals(StandardUnit.MILLILITER, result.unit)
    }

    @Test
    fun `unità pezzi`() {
        val result = parser.parse("3 pezzi di pizza")

        assertEquals(StandardUnit.PIECE, result.unit)
    }

    @Test
    fun `unità confezione`() {
        val result = parser.parse("1 conf di pasta")

        assertEquals(StandardUnit.PACKAGE, result.unit)
    }

    @Test
    fun `pacco e barattolo restano distinti da confezione e vasetto`() {
        assertEquals(StandardUnit.PACK, parser.parse("2 pacchi di pasta").unit)
        assertEquals(StandardUnit.PACKAGE, parser.parse("2 confezioni di pasta").unit)
        assertEquals(StandardUnit.BARATTOLO, parser.parse("2 barattoli di pomodori").unit)
        assertEquals(StandardUnit.JAR, parser.parse("2 vasetti di yogurt").unit)
    }

    // --- Categoria hint ---

    @Test
    fun `hint categoria latticini`() {
        val result = parser.parse("latte 2 litri latticini")

        assertEquals("latticini", result.categoryHint)
        assertTrue(result.confidence > 0.9)
    }

    @Test
    fun `hint categoria bevande`() {
        val result = parser.parse("succo di frutta 1 litro bevande")

        assertNotNull(result.categoryHint)
    }

    // --- Casi limite ---

    @Test
    fun `testo vuoto ritorna confidence zero`() {
        val result = parser.parse("")

        assertEquals(0.0, result.confidence, 0.001)
        assertFalse(result.isValid)
        assertTrue(result.needsClarification)
    }

    @Test
    fun `solo spazi ritorna confidence zero`() {
        val result = parser.parse("   ")

        assertEquals(0.0, result.confidence, 0.001)
        assertFalse(result.isValid)
    }

    @Test
    fun `quantità ma non unità needs clarification`() {
        val result = parser.parse("2 di latte")

        assertEquals("latte", result.productName)
        assertEquals(2.0, result.quantity!!, 0.001)
        assertNull(result.unit)
        assertTrue(result.needsClarification)
    }

    @Test
    fun `comando multi prodotto primo estratto`() {
        val result = parser.parse("latte e caffè")

        // MVP: solo primo prodotto (split su "e")
        assertEquals("latte", result.productName)
    }

    @Test
    fun `parole da rimuovere compra aggiungi`() {
        val result = parser.parse("compra latte")

        assertEquals("latte", result.productName)
        assertFalse(result.productName.contains("compra"))
    }

    @Test
    fun `frase completa`() {
        val result = parser.parse("aggiungi 2 litri di latte intero")

        assertEquals("latte", result.productName)
        assertEquals("Intero", result.variant)
        assertEquals(2.0, result.quantity!!, 0.001)
        assertEquals(StandardUnit.LITER, result.unit)
    }

    @Test
    fun `pane integrale separa variante e mantiene categoria`() {
        val result = parser.parse("aggiungi un chilo di pane integrale")

        assertEquals("pane", result.productName)
        assertEquals("Integrale", result.variant)
        assertEquals("pane", result.categoryHint)
        assertEquals(1.0, result.quantity!!, 0.001)
        assertEquals(StandardUnit.KILOGRAM, result.unit)
        assertEquals(1.0, result.confidence, 0.001)
        assertFalse(result.needsClarification)
    }

    @Test
    fun `punteggiatura finale ignorata`() {
        val result = parser.parse("aggiungi un chilo di pane integrale.")

        assertEquals("pane", result.productName)
        assertEquals("Integrale", result.variant)
        assertEquals(1.0, result.quantity!!, 0.001)
        assertEquals(StandardUnit.KILOGRAM, result.unit)
    }

    @Test
    fun `pane da solo resta prodotto e categoria`() {
        val result = parser.parse("pane")

        assertEquals("pane", result.productName)
        assertNull(result.variant)
        assertEquals("pane", result.categoryHint)
    }

    @Test
    fun `variante multi parola senza lattosio`() {
        val result = parser.parse("latte senza lattosio")

        assertEquals("latte", result.productName)
        assertEquals("Senza lattosio", result.variant)
    }

    @Test
    fun `piu varianti restano in ordine`() {
        val result = parser.parse("pane integrale bio")

        assertEquals("pane", result.productName)
        assertEquals("Integrale bio", result.variant)
    }

    @Test
    fun `nomi composti che terminano con parole chiave categoria non vengono troncati`() {
        val farinaDiRiso = parser.parse("farina di riso")
        assertEquals("farina riso", farinaDiRiso.productName)

        val succoDiFrutta = parser.parse("succo di frutta")
        assertEquals("succo frutta", succoDiFrutta.productName)

        val bastonciniDiPesce = parser.parse("bastoncini di pesce")
        assertEquals("bastoncini pesce", bastonciniDiPesce.productName)

        val biscottiCereali = parser.parse("biscotti ai cereali")
        assertEquals("biscotti ai cereali", biscottiCereali.productName)
    }

    @Test
    fun `preposizioni articolate rimosse correttamente`() {
        val result = parser.parse("2 litri della latte")

        assertEquals("latte", result.productName)
        assertEquals(2.0, result.quantity!!, 0.001)
    }

    @Test
    fun `parola che inizia con di non mutilata`() {
        // "disco" inizia con "di" ma con word boundary non deve essere rimosso
        val result = parser.parse("disco")

        assertEquals("disco", result.productName)
    }

    // La guardia JUnit assorbe l'avvio della classe e del parser; la soglia
    // di 100ms misura solo il parsing, dopo un warm-up.
    @Test(timeout = 15_000)
    fun `parsing completato sotto 100ms`() {
        parser.parse("2 litri di latte") // warm-up

        val start = System.nanoTime()
        parser.parse("2 litri di latte")
        val elapsedMs = (System.nanoTime() - start) / 1_000_000
        assertTrue("parsing ha impiegato ${elapsedMs}ms", elapsedMs < 100)
    }

    @Test
    fun `articoli determinativi ed elisi vengono rimossi dal prodotto`() {
        val pizza = parser.parse("aggiungi la pizza")
        assertEquals("pizza", pizza.productName)
        assertNull(pizza.quantity)
        assertNull(pizza.unit)

        val olio = parser.parse("metti l'olio")
        assertEquals("olio", olio.productName)
        assertNull(olio.unit)

        val spaghetti = parser.parse("prendi gli spaghetti")
        assertEquals("spaghetti", spaghetti.productName)

        val pomodori = parser.parse("compra i pomodori")
        assertEquals("pomodori", pomodori.productName)

        val arancia = parser.parse("aggiungi un'arancia")
        assertEquals("arancia", arancia.productName)
        assertEquals(1.0, arancia.quantity!!, 0.001)
    }

    @Test
    fun `numeri estesi, composti e etti vengono estratti correttamente`() {
        val farina = parser.parse("duecento grammi di farina")
        assertEquals("farina", farina.productName)
        assertEquals(200.0, farina.quantity!!, 0.001)
        assertEquals(StandardUnit.GRAM, farina.unit)

        val mele = parser.parse("un chilo e mezzo di mele")
        assertEquals("mele", mele.productName)
        assertEquals(1.5, mele.quantity!!, 0.001)
        assertEquals(StandardUnit.KILOGRAM, mele.unit)

        val prosciutto = parser.parse("2 etti di prosciutto")
        assertEquals("prosciutto", prosciutto.productName)
        assertEquals(200.0, prosciutto.quantity!!, 0.001)
        assertEquals(StandardUnit.GRAM, prosciutto.unit)

        val bresaola = parser.parse("un etto e mezzo di bresaola")
        assertEquals("bresaola", bresaola.productName)
        assertEquals(150.0, bresaola.quantity!!, 0.001)
        assertEquals(StandardUnit.GRAM, bresaola.unit)
    }

    @Test
    fun `sinonimo unita mappa su PIECE e vasetti mappa su JAR`() {
        val unita = parser.parse("3 unità di mele")
        assertEquals("mele", unita.productName)
        assertEquals(3.0, unita.quantity!!, 0.001)
        assertEquals(StandardUnit.PIECE, unita.unit)

        val vasetti = parser.parse("2 vasetti di yogurt")
        assertEquals("yogurt", vasetti.productName)
        assertEquals(2.0, vasetti.quantity!!, 0.001)
        assertEquals(StandardUnit.JAR, vasetti.unit)

        val pentola = parser.parse("1 pentola")
        assertEquals(StandardUnit.POT, pentola.unit)
    }

    @Test
    fun `frase completa estrae marca nota e conservazione senza rompere ricerca prodotto`() {
        val result = parser.parse(
            "aggiungi 2 confezioni di pizza surgelata Buitoni",
            knownBrands = listOf("Buitoni"),
        )

        assertEquals("pizza surgelata", result.productName)
        assertEquals(2.0, result.quantity!!, 0.001)
        assertEquals(StandardUnit.PACKAGE, result.unit)
        assertEquals("Buitoni", result.brand)
        assertEquals("surgelato", result.condition)
        assertFalse(result.needsClarification)
    }
}
