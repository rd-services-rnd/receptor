package app.receptor.module.sms

import receptor.core.modules.ModuleEventRate
import receptor.core.modules.ModuleProtocol
import receptor.core.modules.texts.TextsEvent
import receptor.core.modules.texts.TextsLimits
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SmsWatchTest {
    @Test fun `an incoming text is one event and oversized encoded texts are refused`() {
        val event = TextsEvent.Received("Example", "📱 text", 123)
        val codec = TextsEvent.TEXT_RECEIVED
        assertEquals("📱 text", codec.parse(codec.encode(event)).body)
        val body = "\u0001".repeat(TextsLimits.BODY_MAX_CODE_POINTS)
        assertFails { codec.encode(TextsEvent.Received("Example", body, 123)) }
    }

    @Test fun `a text that arrives with no watch registered is logged and left unread`() {
        val lines = mutableListOf<String>()

        SmsWatch.onReceived(lines::add) { error("The text was read") }

        assertEquals(listOf("Received text dropped without a watch"), lines)
    }

    @Test fun `the rate cap applies to a rolling second and each new registration`() {
        val first = ModuleEventRate()
        repeat(ModuleProtocol.EVENT_MAX_PER_SECOND) { assertTrue(first.take(50L + it)) }
        assertFalse(first.take(1_049L))
        assertTrue(first.take(1_050L))
        assertFalse(first.take(1_050L))
        assertTrue(ModuleEventRate().take(50L))
    }
}
