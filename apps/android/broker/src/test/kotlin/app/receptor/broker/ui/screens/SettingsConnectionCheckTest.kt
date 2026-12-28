package app.receptor.broker.ui.screens

import app.receptor.broker.StringsXml
import app.receptor.broker.ui.screens.settings.buildConnectionCheck
import app.receptor.uikit.page.Tone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import receptor.core.doctor.ShellCondition

class SettingsConnectionCheckTest {
    private var restarts = 0

    private fun check(condition: ShellCondition) = buildConnectionCheck(condition, { StringsXml.getText(it) }, { "$it ms" }) { restarts++ }

    private fun assertOffersRestart(condition: ShellCondition, text: String, tone: Tone) {
        val check = check(condition)
        assertEquals(text to tone, check.text to check.tone)
        assertEquals("Restart", check.fix)
        val before = restarts
        check.onFix?.invoke()
        assertEquals(before + 1, restarts)
    }

    @Test fun `a connection that answered recently reads green and offers nothing`() {
        val check = check(ShellCondition.Reporting(30_000))
        assertEquals("Receptor answered 30000 ms ago" to Tone.Ok, check.text to check.tone)
        assertNull(check.fix)
    }

    @Test fun `a paused connection reads amber and offers nothing`() {
        val check = check(ShellCondition.Paused)
        assertEquals("Paused" to Tone.Ask, check.text to check.tone)
        assertNull(check.fix)
    }

    @Test fun `a connection still starting reads amber and offers Restart`() {
        assertOffersRestart(ShellCondition.Starting, "No answer", Tone.Ask)
    }

    @Test fun `a silent connection reads red with when it last answered and offers Restart`() {
        assertOffersRestart(ShellCondition.Silent(600_000), "Receptor last answered 600000 ms ago", Tone.Danger)
        assertOffersRestart(ShellCondition.Silent(null), "No answer", Tone.Danger)
    }

    @Test fun `a connection that could not start reads red without the technical reason and offers Restart`() {
        assertOffersRestart(ShellCondition.StartFailed("Server failed: port in use"), "Receptor couldn't start", Tone.Danger)
    }

    @Test fun `a connection that answered but is not running reads red and offers Restart`() {
        assertOffersRestart(ShellCondition.NotRunning(1_000), "Receptor isn't running", Tone.Danger)
    }
}
