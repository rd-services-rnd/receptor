package app.receptor.broker

import app.receptor.broker.activity.toRefusalOwnerText
import app.receptor.broker.activity.ActivityFeed.Refusal
import receptor.core.cli.Reason
import receptor.core.cli.UnavailableCause
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RefusalTest {
    @Test fun onlyAnExpiredWaitIsShownAsATimeout() {
        val busy = Refusal.Known(Reason.BUSY)
        for (message in listOf(null, "Another request is waiting.", "The camera is in use.")) {
            assertEquals("The phone was busy with another request", toRefusalOwnerText(busy, message, ::text))
        }
        val expired = "The owner is being asked something on the phone, and this step ran out of time waiting."
        assertEquals("Waited too long for a request to be answered", toRefusalOwnerText(busy, expired, ::text))
    }

    @Test fun notificationLimitExplainsWhyPostingStopped() {
        val line = toRefusalOwnerText(Refusal.Known(Reason.BUSY), "Too many notifications. Try again in a minute.", ::text)
        assertEquals("Too many notifications in one minute", line)
    }

    private fun text(id: Int, args: List<Any>): String = StringsXml.getText(id).format(*args.toTypedArray())

    private val agentText = "Run `receptor screen app` and try again; this receptor binary may be out of date."

    @Test
    fun `a stored reason is known, unknown or absent`() {
        assertEquals(Refusal.Known(Reason.ABILITY_OFF), Refusal.find("ability-off"))
        assertEquals(Refusal.Unknown, Refusal.find("something-new"))
        assertEquals(null, Refusal.find(null))
    }

    @Test
    fun `a single paused agent says which agent was paused instead of blaming Receptor`() {
        assertEquals(
            "Test Agent 1 was paused",
            toRefusalOwnerText(Refusal.Known(Reason.PAUSED), "The owner paused Test Agent 1 on the phone.", ::text),
        )
        assertEquals(
            "Receptor was paused",
            toRefusalOwnerText(Refusal.Known(Reason.PAUSED), "the owner paused Receptor on the phone.", ::text),
        )
        assertEquals(
            "Receptor was paused",
            toRefusalOwnerText(Refusal.Known(Reason.PAUSED), null, ::text),
        )
    }

    @Test
    fun `every reason has an owner line of its own when the agent's message is missing`() {
        val lines = Reason.entries.associateWith { toRefusalOwnerText(Refusal.Known(it), null, ::text) }
        lines.forEach { (reason, line) -> assertTrue(line.isNotBlank(), reason.key) }
    }

    @Test
    fun `no reason and no unknown refusal shows the agent's message as the owner line`() {
        val parsedForDetail = setOf(Reason.PAUSED, Reason.HIDDEN, Reason.NEVER, Reason.NOT_FOUND, Reason.AMBIGUOUS)
        (Reason.entries - parsedForDetail).forEach { reason ->
            val line = toRefusalOwnerText(Refusal.Known(reason), agentText, ::text)
            assertFalse("receptor" in line.lowercase() && "binary" in line, reason.key)
            assertEquals(toRefusalOwnerText(Refusal.Known(reason), null, ::text), line, reason.key)
        }
        assertEquals("Receptor stopped it", toRefusalOwnerText(Refusal.Unknown, agentText, ::text))
    }

    @Test
    fun `something missing from the phone isn't said to be missing from the screen`() {
        for (message in listOf("Receptor can't find Trip/plan.txt on the phone.", "No contact with id 7.", "Nothing on screen scrolls.")) {
            assertEquals("Couldn't find what it looked for", toRefusalOwnerText(Refusal.Known(Reason.NOT_FOUND), message, ::text))
        }
    }

    @Test
    fun `known refusals read as owner lines and leave out the agent's words`() {
        fun line(reason: Reason) = toRefusalOwnerText(Refusal.Known(reason), agentText, ::text)
        assertEquals("Access was off", line(Reason.ABILITY_OFF))
        assertEquals("Receptor couldn't do it", line(Reason.UNAVAILABLE))
        assertEquals("It failed", line(Reason.FAILED))
        assertEquals("The phone was locked", line(Reason.LOCKED))
        assertEquals("You haven't saved a PIN for that app", line(Reason.NO_PIN))
        assertEquals("No PIN field was showing", line(Reason.NOT_PASSWORD_FIELD))
        assertEquals("This agent can't run code", line(Reason.NO_SHELL))
        assertEquals("No sandbox was available for this agent", line(Reason.NO_SANDBOX))
        assertEquals("This agent's sandbox was full or didn't answer", line(Reason.SANDBOX_FULL))
    }

    @Test
    fun `an unavailable refusal names its cause when the agent's message gives one, and is true for any cause otherwise`() {
        fun line(msg: String?) = toRefusalOwnerText(Refusal.Known(Reason.UNAVAILABLE), msg, ::text)
        assertEquals("Couldn't tell which app was open", line(UnavailableCause.FRONT_APP_UNKNOWN.message))
        assertEquals("This phone has no address for sharing files by link", line(UnavailableCause.NO_LINK_ADDRESS.message))
        assertEquals("Receptor couldn't do it", line("A batch can ask about at most 20 steps; this one has 21."))
        assertEquals("Receptor couldn't do it", line(null))
    }

    @Test
    fun `stopping asking after declined or missed requests is named as Receptor's doing, with the real limits`() {
        assertEquals(
            "Receptor stopped asking for 10 minutes after 3 declined or missed requests",
            toRefusalOwnerText(Refusal.Known(Reason.ASKING_PAUSED), agentText, ::text),
        )
    }
}
