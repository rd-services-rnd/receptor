package app.receptor.module.pin

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PinFormTest {
    private val first = FakeDigits()
    private val second = FakeDigits()

    private fun findProblem(hasSavedPin: Boolean, pin: String, again: String): PinProblem? {
        first.text = pin
        second.text = again
        return PinForm(hasSavedPin, first, second).findProblem("Pay")
    }

    @Test fun `two matching PINs of 4 to 16 digits are right`() {
        assertNull(findProblem(false, "5001", "5001"))
        assertNull(findProblem(true, "5001500150015001", "5001500150015001"))
    }

    @Test fun `two empty fields keep a saved PIN and are wrong without one`() {
        assertNull(findProblem(true, "", ""))
        assertEquals(PinProblem.DIGITS, findProblem(false, "", ""))
    }

    @Test fun `one empty field is always wrong`() {
        assertEquals(PinProblem.MISMATCH, findProblem(true, "5001", ""))
        assertEquals(PinProblem.DIGITS, findProblem(true, "", "5001"))
    }

    @Test fun `a short a long and a different PIN are wrong`() {
        assertEquals(PinProblem.DIGITS, findProblem(false, "500", "500"))
        assertEquals(PinProblem.DIGITS, findProblem(false, "50015001500150015", "50015001500150015"))
        assertEquals(PinProblem.MISMATCH, findProblem(false, "5001", "5002"))
    }

    @Test fun `an empty label is wrong before the digits are read`() {
        assertEquals(PinProblem.LABEL, PinForm(false, first, second).findProblem("  "))
    }

    @Test fun `leaving an empty field is not a problem`() {
        val form = PinForm(false, first, second)
        assertNull(form.findProblemAfterLeavingFirst())
        assertNull(form.findProblemAfterLeavingSecond())
        first.text = "50"
        assertEquals(PinProblem.DIGITS, form.findProblemAfterLeavingFirst())
        first.text = "5001"
        second.text = "5002"
        assertNull(form.findProblemAfterLeavingFirst())
        assertEquals(PinProblem.MISMATCH, form.findProblemAfterLeavingSecond())
    }
}
