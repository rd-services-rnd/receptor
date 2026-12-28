package app.receptor.uikit.control

import androidx.compose.foundation.text.KeyboardActionScope
import androidx.compose.ui.text.input.ImeAction
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ImeDoneTest {
    private class RecordingScope(val steps: MutableList<String>) : KeyboardActionScope {
        override fun defaultKeyboardAction(imeAction: ImeAction) { steps += "default:$imeAction" }
    }

    @Test fun `a text line without a handler keeps the keyboard's own Done`() {
        assertNull(ImeDone.toKeyboardActions(null).onDone)
    }

    @Test fun `Done on a text line closes the keyboard and then submits`() {
        val steps = mutableListOf<String>()
        val actions = ImeDone.toKeyboardActions { steps += "submit" }
        actions.onDone!!.invoke(RecordingScope(steps))
        assertEquals(listOf("default:${ImeAction.Done}", "submit"), steps)
    }

    @Test fun `a PIN field without a handler keeps the keyboard's own Done`() {
        assertNull(ImeDone.toKeyboardActionHandler(null))
    }

    @Test fun `Done on a PIN field closes the keyboard and then submits`() {
        val steps = mutableListOf<String>()
        val handler = ImeDone.toKeyboardActionHandler { steps += "submit" }!!
        handler.onKeyboardAction { steps += "default" }
        assertEquals(listOf("default", "submit"), steps)
    }
}
