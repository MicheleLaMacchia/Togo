package it.togo.app.domain.voice

import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceNewProductCategoryParserTest {
    private val parser = VoiceTurnParser()

    @Test
    fun `riconosce conferma alternative indizi e controlli`() {
        val cases = mapOf(
            "s\u00ec" to NewProductCategoryTurnResult.AcceptSuggestion,
            "va bene" to NewProductCategoryTurnResult.AcceptSuggestion,
            "no, altra" to NewProductCategoryTurnResult.NextSuggestion,
            "no, surgelati" to NewProductCategoryTurnResult.CategoryHint("surgelati"),
            "simile ai piselli freschi" to NewProductCategoryTurnResult.SimilarTo("piselli freschi"),
            "come le zucchine" to NewProductCategoryTurnResult.SimilarTo("zucchine"),
            "da classificare" to NewProductCategoryTurnResult.ParkUnclassified(true),
            "non alimentari" to NewProductCategoryTurnResult.ParkUnclassified(false),
            "a mano" to NewProductCategoryTurnResult.OpenManual,
            "ripeti" to NewProductCategoryTurnResult.RepeatPrompt,
            "annulla" to NewProductCategoryTurnResult.Cancel,
            "" to NewProductCategoryTurnResult.Unrecognized,
        )
        cases.forEach { (raw, expected) ->
            assertEquals(raw, expected, parser.parseNewProductCategoryTurn(raw))
        }
    }
}
