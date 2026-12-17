package it.togo.app.domain.voice

import it.togo.app.domain.model.CanonicalProduct
import it.togo.app.domain.model.ResolutionOption
import it.togo.app.domain.model.StandardUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceTurnParserTest {

    private val parser = VoiceTurnParser()

    private val candidates = listOf(
        CanonicalProduct(1L, "Pizza Surgelata", 10L),
        CanonicalProduct(2L, "Base per pizza", 11L),
        CanonicalProduct(3L, "Preparato per pizza", 12L),
        CanonicalProduct(4L, "Pizza Fresca", 10L),
    )

    @Test
    fun `disambiguazione riconosce ordinali keyword nuovo prodotto e annulla`() {
        val ord = parser.parseDisambiguationChoice("la prima", candidates)
        assertTrue(ord is DisambiguationTurnResult.Selected)
        assertEquals(1L, (ord as DisambiguationTurnResult.Selected).product.id)

        val ordTrailing = parser.parseDisambiguationChoice("la seconda due confezioni", candidates)
        assertTrue(ordTrailing is DisambiguationTurnResult.Selected)
        assertEquals(2L, (ordTrailing as DisambiguationTurnResult.Selected).product.id)
        assertEquals(2.0, ordTrailing.trailingCommand?.quantity!!, 0.001)
        assertEquals(StandardUnit.PACKAGE, ordTrailing.trailingCommand?.unit)

        val kw = parser.parseDisambiguationChoice("preparato", candidates)
        assertTrue(kw is DisambiguationTurnResult.Selected)
        assertEquals(3L, (kw as DisambiguationTurnResult.Selected).product.id)

        val ambiguousKw = parser.parseDisambiguationChoice("pizza", candidates)
        assertEquals(DisambiguationTurnResult.Unrecognized, ambiguousKw)

        val outOfRange = parser.parseDisambiguationChoice("la quinta", candidates)
        assertEquals(DisambiguationTurnResult.Unrecognized, outOfRange)

        assertEquals(DisambiguationTurnResult.NewProduct, parser.parseDisambiguationChoice("nuovo prodotto", candidates))
        assertEquals(DisambiguationTurnResult.NewProduct, parser.parseDisambiguationChoice("nessuno di questi", candidates))
        assertEquals(DisambiguationTurnResult.Cancel, parser.parseDisambiguationChoice("annulla", candidates))
    }

    @Test
    fun `turno quantita usa PIECE come default e gestisce unita compatibili incompatibili e controlli`() {
        val units = listOf(StandardUnit.PIECE, StandardUnit.PACKAGE, StandardUnit.GRAM, StandardUnit.KILOGRAM)

        val bareNumber = parser.parseQuantityTurn("due", units)
        assertEquals(QuantityTurnResult.Parsed(2.0, StandardUnit.PIECE), bareNumber)

        val hectograms = parser.parseQuantityTurn("due etti", units)
        assertEquals(QuantityTurnResult.Parsed(200.0, StandardUnit.GRAM), hectograms)

        val withBrand = parser.parseQuantityTurn("due confezioni buitoni", units, knownBrands = listOf("Buitoni"))
        assertEquals(
            QuantityTurnResult.Parsed(2.0, StandardUnit.PACKAGE, bonusBrand = "Buitoni"),
            withBrand,
        )

        val incompatible = parser.parseQuantityTurn("2 litri", units)
        assertTrue(incompatible is QuantityTurnResult.IncompatibleUnit)

        assertEquals(QuantityTurnResult.Control(VoiceGlobalControl.SKIP_FIELD), parser.parseQuantityTurn("salta", units))
        assertEquals(QuantityTurnResult.Control(VoiceGlobalControl.FINISH_EARLY), parser.parseQuantityTurn("basta", units))
        assertEquals(QuantityTurnResult.Control(VoiceGlobalControl.OPEN_MANUAL), parser.parseQuantityTurn("inserisci a mano", units))
        assertEquals(QuantityTurnResult.Control(VoiceGlobalControl.CANCEL_SESSION), parser.parseQuantityTurn("annulla", units))
    }

    @Test
    fun `turno attributi pulisce prefissi conserva casing marche note e preserva senza glutine`() {
        val brand = parser.parseAttributeTurn(
            raw = "di marca mulino bianco",
            kind = AttributeFieldKind.BRAND,
            knownBrands = listOf("Mulino Bianco"),
        )
        assertEquals(AttributeTurnResult.Value("Mulino Bianco"), brand)

        val skipBrand = parser.parseAttributeTurn("senza marca", AttributeFieldKind.BRAND)
        assertEquals(AttributeTurnResult.Control(VoiceGlobalControl.SKIP_FIELD), skipBrand)

        val variantGlutenFree = parser.parseAttributeTurn("senza glutine", AttributeFieldKind.VARIANT)
        assertEquals(AttributeTurnResult.Value("Senza glutine"), variantGlutenFree)

        val conditionFrozen = parser.parseAttributeTurn(
            raw = "surgelata",
            kind = AttributeFieldKind.CONDITION,
            conditionOptions = listOf("Fresco", "Surgelato"),
        )
        assertEquals(AttributeTurnResult.Value("Surgelato"), conditionFrozen)

        val badCondition = parser.parseAttributeTurn(
            raw = "boh",
            kind = AttributeFieldKind.CONDITION,
            conditionOptions = listOf("Fresco", "Surgelato"),
        )
        assertEquals(AttributeTurnResult.Unrecognized, badCondition)
    }

    @Test
    fun `scelta duplicato distingue correttamente somma sostituisci a parte e annulla`() {
        assertEquals(DuplicateTurnResult.Chosen(ResolutionOption.SUM), parser.parseDuplicateChoice("somma"))
        assertEquals(DuplicateTurnResult.Chosen(ResolutionOption.REPLACE), parser.parseDuplicateChoice("sostituisci"))
        assertEquals(DuplicateTurnResult.Chosen(ResolutionOption.SEPARATE), parser.parseDuplicateChoice("aggiungilo a parte"))
        assertEquals(DuplicateTurnResult.Chosen(ResolutionOption.SEPARATE), parser.parseDuplicateChoice("separato"))
        assertEquals(DuplicateTurnResult.Chosen(ResolutionOption.CANCEL), parser.parseDuplicateChoice("annulla"))
        assertEquals(DuplicateTurnResult.Unrecognized, parser.parseDuplicateChoice("forse dopo"))
    }

    @Test
    fun `conferma finale riconosce si no e inserisci a mano`() {
        assertEquals(ConfirmationTurnResult.Confirmed, parser.parseConfirmationChoice("sì"))
        assertEquals(ConfirmationTurnResult.Confirmed, parser.parseConfirmationChoice("Confermo, vai"))
        assertEquals(ConfirmationTurnResult.Declined, parser.parseConfirmationChoice("no grazie"))
        assertEquals(ConfirmationTurnResult.Declined, parser.parseConfirmationChoice("annulla"))
        assertEquals(ConfirmationTurnResult.OpenManual, parser.parseConfirmationChoice("inserisci a mano"))
        assertEquals(ConfirmationTurnResult.Unrecognized, parser.parseConfirmationChoice("cambia prezzo"))
    }

    @Test
    fun `risposte ambigue non autorizzano modifiche`() {
        listOf("non sostituire", "non sommare", "somma o sostituisci", "non aggiungere a parte")
            .forEach { assertEquals(DuplicateTurnResult.Unrecognized, parser.parseDuplicateChoice(it)) }
        assertEquals(ConfirmationTurnResult.Unrecognized, parser.parseConfirmationChoice("sì ma cambia la quantità"))
        assertEquals(ConfirmationTurnResult.Confirmed, parser.parseConfirmationChoice("conferma"))
    }

    @Test
    fun `ripeti viene riconosciuto su disambiguazione duplicato e conferma`() {
        val candidates = listOf(
            it.togo.app.domain.model.CanonicalProduct(1L, "Mele", 10L),
            it.togo.app.domain.model.CanonicalProduct(2L, "Mele rosse", 10L),
        )
        assertEquals(DisambiguationTurnResult.RepeatPrompt, parser.parseDisambiguationChoice("ripeti", candidates = candidates))
        assertEquals(DuplicateTurnResult.RepeatPrompt, parser.parseDuplicateChoice("non ho sentito"))
        assertEquals(ConfirmationTurnResult.RepeatPrompt, parser.parseConfirmationChoice("puoi ripetere"))
    }

    @Test
    fun `keyword duplicato e conferma coprono sinonimi state-machines`() {
        assertEquals(DuplicateTurnResult.Chosen(ResolutionOption.SEPARATE), parser.parseDuplicateChoice("nuova voce"))
        assertEquals(DuplicateTurnResult.Chosen(ResolutionOption.SEPARATE), parser.parseDuplicateChoice("entrambe"))
        assertEquals(DuplicateTurnResult.Chosen(ResolutionOption.REPLACE), parser.parseDuplicateChoice("sostituire"))
        assertEquals(DuplicateTurnResult.Chosen(ResolutionOption.SUM), parser.parseDuplicateChoice("sommare"))
        assertEquals(ConfirmationTurnResult.OpenManual, parser.parseConfirmationChoice("crea nuovo"))
        assertEquals(ConfirmationTurnResult.Declined, parser.parseConfirmationChoice("niente"))
    }
}
