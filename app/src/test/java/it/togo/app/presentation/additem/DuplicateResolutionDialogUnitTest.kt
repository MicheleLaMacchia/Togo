package it.togo.app.presentation.additem

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import it.togo.app.domain.model.StandardUnit
import it.togo.app.ui.theme.TogoTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DuplicateResolutionDialogUnitTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `con unita compatibili formatta quantita e somma convertita`() {
        composeRule.setContent {
            TogoTheme(darkTheme = false) {
                DuplicateResolutionDialog(
                    productName = "Latte",
                    currentQuantity = 1.0,
                    newQuantity = 500.0,
                    canSum = true,
                    currentUnit = StandardUnit.LITER,
                    newUnit = StandardUnit.MILLILITER,
                    isInCheckedSection = false,
                    onSelect = {},
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("\"Latte\" è già presente (1 L). Nuova aggiunta: 500 ml. Cosa vuoi fare?")
            .assertIsDisplayed()
        composeRule.onNodeWithText("Somma quantità (+500 ml → 1.5 L)")
            .assertIsDisplayed()
    }

    @Test
    fun `item in Presi mostra indicazione dedicata nel messaggio`() {
        composeRule.setContent {
            TogoTheme(darkTheme = false) {
                DuplicateResolutionDialog(
                    productName = "Mele",
                    currentQuantity = 2.0,
                    newQuantity = 1.0,
                    canSum = true,
                    currentUnit = StandardUnit.PIECE,
                    newUnit = StandardUnit.PIECE,
                    isInCheckedSection = true,
                    onSelect = {},
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("\"Mele\" è già presente in «Presi» (2 pz). Nuova aggiunta: 1 pz. Cosa vuoi fare?")
            .assertIsDisplayed()
    }
}
