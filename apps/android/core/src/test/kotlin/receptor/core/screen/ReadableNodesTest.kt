package receptor.core.screen

import receptor.core.apps.SystemPackages
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ReadableNodesTest {
    private val ui = SystemPackages.SYSTEM_UI
    private val hidden = HiddenNotificationText.Known(listOf("You paid Sam £40"))

    @Test fun `in the system UI, an element mentioning a hidden notification is not readable`() {
        val shade = ReadableNodes(ui, hidden)
        assertFalse(shade.isReadable("You paid Sam £40 at the corner shop", null))
        assertFalse(shade.isReadable(null, "Bank notification: You paid Sam £40"))
        assertTrue(shade.isReadable("10:42", null))
    }

    @Test fun `in an app, every element is readable`() {
        assertTrue(ReadableNodes("com.notes", hidden).isReadable("You paid Sam £40", null))
    }

    @Test fun `without notification access, the system UI can't be read at all`() {
        assertTrue(ReadableNodes(ui, HiddenNotificationText.Unknown).isUnreadable)
        assertFalse(ReadableNodes("com.notes", HiddenNotificationText.Unknown).isUnreadable)
        assertFalse(ReadableNodes(ui, hidden).isUnreadable)
    }

    @Test fun `a hint or referenced label that mentions a hidden notification is dropped, so a field can't be found by it`() {
        val shade = ReadableNodes(ui, hidden)
        val reply = FieldTexts(hint = shade.toReadableText("Reply to You paid Sam £40"), description = null, text = null,
            isPassword = false, isProtected = false, labelledBy = shade.toReadableText("You paid Sam £40"))
        assertFalse(reply.isLabelled("Sam"))
        assertEquals("Reply", shade.toReadableText("Reply"))
        assertEquals("You paid Sam £40", ReadableNodes("com.notes", hidden).toReadableText("You paid Sam £40"))
    }
}
