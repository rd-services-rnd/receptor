package receptor.core.screen

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FieldTextsTest {
    @Test fun `a password field is never found by what it holds`() {
        assertFalse(FieldTexts(hint = null, description = null, text = "7", isPassword = true, isProtected = false, labelledBy = null).isLabelled("7"))
    }

    @Test fun `a password field is found by its hint or label`() {
        assertTrue(FieldTexts(hint = "PIN", description = null, text = "7", isPassword = true, isProtected = false, labelledBy = null).isLabelled("pin"))
        assertTrue(FieldTexts(hint = null, description = null, text = null, isPassword = true, isProtected = false, labelledBy = "Passcode").isLabelled("Passcode"))
    }

    @Test fun `a plain field is still found by its text`() {
        assertTrue(FieldTexts(hint = null, description = null, text = "Search mail", isPassword = false, isProtected = false, labelledBy = null).isLabelled("search"))
    }

    @Test fun `a field holding a saved PIN is never found, by any of its texts`() {
        val field = FieldTexts(hint = "4821", description = "4821", text = "4821", isPassword = false, isProtected = true, labelledBy = "4821")
        assertFalse(field.isLabelled("4821"))
        assertFalse(field.isLabelled("82"))
    }
}
