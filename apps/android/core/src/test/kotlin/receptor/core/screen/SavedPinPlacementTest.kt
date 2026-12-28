package receptor.core.screen

import kotlin.test.Test
import kotlin.test.assertEquals

class SavedPinPlacementTest {
    private data class Node(val isPassword: Boolean, val pkg: String)

    private val bank = "com.bank"
    private val placement = SavedPinPlacement<Node> { it.isPassword && it.pkg == bank }
    private val passwordField = Node(isPassword = true, pkg = bank)
    private val plainField = Node(isPassword = false, pkg = bank)
    private val otherAppPasswordField = Node(isPassword = true, pkg = "com.chat")

    @Test fun `a focused plain field is refused even with a keypad showing`() {
        assertEquals(SavedPinPlace.NoPasswordField, placement.toPlace(plainField, passwordField, hasEveryDigitKey = true))
        assertEquals(SavedPinPlace.NoPasswordField, placement.toPlace(plainField, passwordField, hasEveryDigitKey = false))
    }

    @Test fun `a keypad with no password field on screen is refused`() {
        assertEquals(SavedPinPlace.NoPasswordField, placement.toPlace(null, null, hasEveryDigitKey = true))
    }

    @Test fun `a password field in another app is refused`() {
        assertEquals(SavedPinPlace.NoPasswordField, placement.toPlace(otherAppPasswordField, passwordField, hasEveryDigitKey = true))
    }

    @Test fun `a focused password field takes the keypad, or the text when no keypad shows`() {
        assertEquals(SavedPinPlace.Keypad(passwordField), placement.toPlace(passwordField, null, hasEveryDigitKey = true))
        assertEquals(SavedPinPlace.Field(passwordField), placement.toPlace(passwordField, null, hasEveryDigitKey = false))
    }

    @Test fun `with nothing focused, the app's visible password field is the target`() {
        assertEquals(SavedPinPlace.Keypad(passwordField), placement.toPlace(null, passwordField, hasEveryDigitKey = true))
        assertEquals(SavedPinPlace.Field(passwordField), placement.toPlace(null, passwordField, hasEveryDigitKey = false))
    }
}
