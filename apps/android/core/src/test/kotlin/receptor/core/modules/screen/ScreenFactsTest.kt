package receptor.core.modules.screen

import kotlinx.serialization.json.Json
import java.util.IllformedLocaleException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ScreenFactsTest {
    private val bounds = Bounds(10, 20, 30, 40)
    private val node = Node(1, null, "example.app", bounds, setOf(NodeFlag.CHECKED))
    private val window = Window(1, WindowType.APPLICATION, node.packageName, true, listOf("en-GB"), emptyList())

    @Test fun optionalNodeFactsKeepTheirWireNames() {
        val extended = node.copy(className = "android.widget.CheckBox", hint = "Accept", labelFor = 2)
        val encoded = Json.encodeToString(extended)
        assertTrue(encoded.contains("\"class\":\"android.widget.CheckBox\""))
        assertTrue(encoded.contains("\"flags\":[\"checked\"]"))
        assertTrue(encoded.contains("\"labelFor\":2"))
        assertEquals(extended, Json.decodeFromString<Node>(encoded))
        assertEquals(node, Json.decodeFromString<Node>(Json.encodeToString(node)))
    }

    @Test fun nodeAndWindowCapsCountCodePoints() {
        val character = "\uD83D\uDE00"
        node.copy(className = character.repeat(ScreenLimits.NODE_CLASS_MAX_CODE_POINTS))
        assertFailsWith<IllegalArgumentException> {
            node.copy(className = character.repeat(ScreenLimits.NODE_CLASS_MAX_CODE_POINTS + 1))
        }
        assertFailsWith<IllegalArgumentException> {
            node.copy(hint = character.repeat(ScreenLimits.NODE_TEXT_MAX_CODE_POINTS + 1))
        }
        assertFailsWith<IllegalArgumentException> {
            window.copy(texts = listOf(character.repeat(ScreenLimits.WINDOW_TEXT_MAX_CODE_POINTS + 1)))
        }
        assertFailsWith<IllegalArgumentException> {
            window.copy(texts = List(ScreenLimits.WINDOW_MAX_TEXTS + 1) { "Text" })
        }
        assertFailsWith<IllegalArgumentException> {
            window.copy(locales = List(ScreenLimits.WINDOW_MAX_LOCALES + 1) { "en-GB" })
        }
        assertFailsWith<IllformedLocaleException> { window.copy(locales = listOf("en_GB")) }
    }
}
