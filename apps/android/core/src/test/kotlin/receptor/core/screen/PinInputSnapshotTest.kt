package receptor.core.screen

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

class PinInputSnapshotTest {
    @Test fun `a PIN is 4 to 16 digits, and a PIN field keeps the first 16 digits typed`() {
        val alphabet = listOf('0', '1', '9', '١', '１', '२', '²', 'x', '-', ' ', '\n', '\uD835', '\uDFCE')
        val random = Random(0)
        val inputs = (0..24).flatMap { length -> alphabet.map { it.toString().repeat(length) } } +
            List(512) { List(random.nextInt(25)) { alphabet[random.nextInt(alphabet.size)] }.joinToString("") }
        for (typed in inputs) {
            val isPin = typed.length in 4..16 && typed.all { it.isDigit() }
            assertEquals(isPin, PinInput.isValid(typed), typed)
            assertEquals(isPin, SavedPin.find(typed) != null, typed)
            assertEquals(typed.filter { it.isDigit() }.take(16), PinInput.filterAndLimitDigits(typed), typed)
        }
        assertEquals(listOf(false, true, true, false), listOf("123", "1234", "1".repeat(16), "1".repeat(17)).map(PinInput::isValid))
        assertEquals("19١", PinInput.filterAndLimitDigits("1x9-١²"))
    }
}
