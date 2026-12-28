package app.receptor.broker

import app.receptor.broker.activity.ActivityFeed
import app.receptor.broker.activity.findAgentStatus
import app.receptor.broker.approval.Approvals
import app.receptor.broker.notify.BrokerNotifications
import app.receptor.broker.problems.ProblemWords
import app.receptor.broker.notify.buildUnaskedTitle
import app.receptor.broker.approval.ApprovalFlows
import receptor.core.auth.SignInTitle
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BrokerNotificationsTest {
    private val outage = ProblemWords("This phone isn't linked any more", null)

    private fun text(id: Int, args: List<Any>): String = StringsXml.getText(id).format(*args.toTypedArray())

    @Test fun `blocked notifications leave no shown key and an unchanged allowed status keeps its key`() {
        fun key(allowed: Boolean) = BrokerNotifications.statusKey(allowed, false, null, 0, null)
        assertNull(key(false))
        val shown = key(true)
        assertTrue(shown != null)
        assertEquals(shown, key(true))
        assertTrue(shown != BrokerNotifications.statusKey(true, true, null, 0, null))
        assertTrue(shown != BrokerNotifications.statusKey(true, false, outage, 0, null))
    }

    @Test fun `an action sent without asking is named, or said plainly when it has no words`() {
        assertEquals("Claude sent a text to Bob", buildUnaskedTitle("Claude", "Sent a text to Bob", ::text))
        assertEquals("Claude acted without asking", buildUnaskedTitle("Claude", null, ::text))
    }

    private fun signIn(via: String, match: receptor.core.auth.MatchNumber? = null) = Approvals.Request(
        "s1", Approvals.Kind.SIGN_IN, "", "Claude", SignInTitle.build("Claude"), null, null, "", null, null, 1_000L, via = via, match = match,
    )

    @Test fun `the notification shows all three choices without singling out the answer`() {
        val match = receptor.core.auth.MatchNumber.build(receptor.core.testIds())
        val request = signIn("Your Receptor address: abc.example.com", match)
        val choices = match.choices.joinToString(" · ")
        assertEquals("$choices\nCame through your Receptor address", BrokerNotifications.findRequestText(request, ::text))
    }

    @Test fun `a sign-in notification names the route the way Connections does, and says nothing for this phone`() {
        assertEquals("Came through your Receptor address", BrokerNotifications.findRequestText(signIn("Your Receptor address: abc.example.com"), ::text))
        assertEquals("Came through Tailscale", BrokerNotifications.findRequestText(signIn("Tailscale: laptop"), ::text))
        assertEquals("Came through phone.example.com", BrokerNotifications.findRequestText(signIn("phone.example.com"), ::text))
        assertNull(BrokerNotifications.findRequestText(signIn("This phone"), ::text))
        assertNull(BrokerNotifications.findRequestText(signIn(""), ::text))
        assertFalse("notify_request_sign_in" in StringsXml.texts)
    }

    @Test fun `the request screen and the notification take the route from one phrase`() {
        val routes = listOf("Your Receptor address: abc.example.com", "Tailscale: laptop", "phone.example.com", "This phone", "")
        routes.forEach { via ->
            assertEquals(ApprovalFlows.findRouteText(via, ::text), BrokerNotifications.findRequestText(signIn(via), ::text), via)
        }
        val detail = BrokerSourceTree.get("Detail.kt").readText()
        assertTrue("ApprovalFlows.findRouteText(r.via," in detail)
        assertFalse("approval_came_through" in StringsXml.texts)
        assertFalse("notify_request_came_through" in StringsXml.texts)
    }

    @Test fun `restoring a request notification suppresses alerts and full-screen intent`() {
        val restored = BrokerNotifications.requestAlertPolicy(silent = true, opensOverLockScreen = true)
        assertTrue(restored.isSilent)
        assertFalse(restored.useFullScreenIntent)
    }

    @Test fun `initial non-silent request keeps full-screen intent only when the kind allows it`() {
        assertEquals(
            BrokerNotifications.RequestAlertPolicy(useFullScreenIntent = true, isSilent = false),
            BrokerNotifications.requestAlertPolicy(silent = false, opensOverLockScreen = true),
        )
        assertEquals(
            BrokerNotifications.RequestAlertPolicy(useFullScreenIntent = false, isSilent = false),
            BrokerNotifications.requestAlertPolicy(silent = false, opensOverLockScreen = false),
        )
    }

    @Test fun `a waiting request takes precedence over its unfinished command in the status notification`() {
        val command = ActivityFeed.Line(ActivityFeed.Kind.SHELL, 10, "agent", "Inspector", "Ran a command", isPlainExec = true)
        val owner = command.copy(actor = "owner", pendingRequestId = "sign-in")
        for (act in listOf("read calendar events", "take a photo", "check the location", "tap a button")) {
            val asked = text(R.string.feed_asked_to, listOf(act))
            val waiting = command.copy(kind = ActivityFeed.Kind.ASKED, sentence = asked, pendingRequestId = "request", isPlainExec = false)
            val status = findAgentStatus(listOf(owner, command, waiting))
            assertEquals("Inspector: asked to $act · 09:12", BrokerNotifications.buildStatusText(false, null, 1, status, ::text) { "09:12" })
            assertEquals(asked, findAgentStatus(listOf(waiting.copy(pendingRequestId = null), command))?.sentence)
        }
        assertEquals(command, findAgentStatus(listOf(owner, command)))
        assertNull(findAgentStatus(listOf(owner)))
    }

    @Test fun `the status notification gives pause and disconnected states precedence`() {
        fun status(paused: Boolean, connectionCount: Int, last: ActivityFeed.Line?) =
            BrokerNotifications.buildStatusText(paused, null, connectionCount, last, ::text) { "09:12" }
        val last = ActivityFeed.Line(ActivityFeed.Kind.ACTED, at = 0, actor = "agent", who = "Claude", sentence = "Sent a text to Bob")
        assertEquals("Agents can't use this phone.", status(paused = true, connectionCount = 2, last = last))
        assertEquals("Nothing is connected.", status(paused = false, connectionCount = 0, last = null))
        assertEquals("Claude: sent a text to Bob · 09:12", status(paused = false, connectionCount = 2, last = last))
        assertEquals("1 connection", status(paused = false, connectionCount = 1, last = null))
        assertEquals("2 connections", status(paused = false, connectionCount = 2, last = null))
    }

    @Test fun `the status notification stops saying Receptor is on when no agent can reach the phone`() {
        fun title(paused: Boolean, hasOutage: Boolean) = StringsXml.getText(BrokerNotifications.findStatusTitle(paused, hasOutage))
        assertEquals("Receptor is on", title(paused = false, hasOutage = false))
        assertEquals("Agents can't reach this phone", title(paused = false, hasOutage = true))
        assertEquals("Receptor is paused", title(paused = true, hasOutage = true))
        assertEquals("This phone isn't linked any more.", BrokerNotifications.buildStatusText(false, outage, 2, null, ::text) { "09:12" })
        assertEquals("Agents can't use this phone.", BrokerNotifications.buildStatusText(true, outage, 2, null, ::text) { "09:12" })
    }
}
