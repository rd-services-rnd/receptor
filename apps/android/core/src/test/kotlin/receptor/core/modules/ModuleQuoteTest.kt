package receptor.core.modules

import kotlin.test.Test
import kotlin.test.assertEquals

class ModuleQuoteTest {
    @Test fun trimsTextAndCapsByCodePoints() {
        assertEquals("Read the screen", ModuleQuote.singleLine("  Read the screen  ", 80))
        assertEquals("📱📱📱…", ModuleQuote.singleLine("📱📱📱📱", 3))
        assertEquals("Hello…", ModuleQuote.singleLine("Hello world", 6))
    }
    @Test fun stripsDirectionOverridesAndKeepsTextOnOneLine() {
        assertEquals("read the screen", ModuleQuote.singleLine("read\u202E the\nscreen\u2069", 80))
    }
}
