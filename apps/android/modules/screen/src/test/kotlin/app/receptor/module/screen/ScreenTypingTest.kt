package app.receptor.module.screen

import receptor.core.modules.screen.NodeRef
import receptor.core.modules.screen.ScreenRefusal
import receptor.core.modules.screen.ScreenRequest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ScreenTypingTest {
    private val ref = NodeRef("current", 1)

    private fun request(text: String, append: Boolean, secret: Boolean) =
        ScreenRequest.Type("example.app", ref, text, append, secret)

    @Test fun secretTypingWritesTheTextAndForgetsCachedNodes() {
        var field = "prefix "
        var forgotten = false
        ScreenTyping.type(request("private input", append = true, secret = true), { field }, { field = it; true }) { forgotten = true }
        assertEquals("prefix private input", field)
        assertTrue(forgotten)
    }

    @Test fun failedSecretTypingStillForgetsCachedNodesAndRefusesWithoutTheText() {
        var forgotten = false
        val failure = assertFailsWith<ModuleCallFailure> {
            ScreenTyping.type(request("private input", append = false, secret = true), { null }, { false }) { forgotten = true }
        }
        assertTrue(forgotten)
        assertEquals("""{"reason":"failed"}""", failure.reason.encode())
    }

    @Test fun ordinaryTypingKeepsCachedNodes() {
        var field = ""
        var forgotten = false
        ScreenTyping.type(request("plain input", append = false, secret = false), { error("Replace does not read the field") }, { field = it; true }) { forgotten = true }
        assertEquals("plain input", field)
        assertFalse(forgotten)
    }
}
