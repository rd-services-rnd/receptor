package receptor.core.screen

import kotlinx.serialization.SerializationException
import kotlinx.serialization.serializer
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull

class SavedPinTest {
    private val pins = listOf("0000", "739154", "1234567890123456") +
        List(200) { i -> Random(i).let { r -> (1..r.nextInt(4, 17)).joinToString("") { r.nextInt(10).toString() } } }

    @Test fun `a saved PIN prints as a fixed mask and never as its digits`() {
        for (digits in pins) {
            val pin = checkNotNull(SavedPin.find(digits))
            val printed = listOf(pin.toString(), "$pin", "typed $pin", listOf(pin).toString(), mapOf("pin" to pin).toString(), Pair(pin, pin).toString())
            for (text in printed) assertFalse(digits in text, "printed the digits in: $text")
            assertEquals("[PIN]", pin.toString())
        }
    }

    @Test fun `a saved PIN has no serialiser and is not Java serialisable`() {
        assertFailsWith<SerializationException> { serializer<SavedPin>() }
        assertFalse(java.io.Serializable::class.java.isAssignableFrom(SavedPin::class.java))
    }

    @Test fun `the digits come out only through the reveal function`() {
        for (digits in pins) assertEquals(digits, SavedPin.find(digits)?.revealDigitsToSealOrType())
    }

    @Test fun `only 4 to 16 digits make a saved PIN`() {
        for (text in listOf("", "123", "12345678901234567", "12a4", "73 9154")) assertNull(SavedPin.find(text))
        assertEquals("739154", SavedPin.find("739154")?.revealDigitsToSealOrType())
    }
}
