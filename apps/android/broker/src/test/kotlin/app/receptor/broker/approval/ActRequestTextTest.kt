package app.receptor.broker.approval

import app.receptor.broker.R
import app.receptor.broker.StringsXml
import receptor.core.cli.Description
import receptor.core.cli.Tier
import receptor.core.policy.ConfirmRequest
import receptor.core.policy.MessagingAct
import receptor.core.policy.RequestKind
import receptor.core.policy.RequestTitle
import kotlin.test.Test
import kotlin.test.assertEquals

class ActRequestTextTest {
    private fun shownFor(id: Int, vararg args: Any): String = StringsXml.getText(id).format(*args)

    @Test
    fun `the sign-in request asks the owner to choose a mode for the agent and connects it by name`() {
        assertEquals("Choose a mode for Claude", shownFor(R.string.approval_choose_mode, "Claude"))
        assertEquals("Connect Claude", shownFor(R.string.approval_connect, "Claude"))
        assertEquals("Connect Claude?", shownFor(R.string.approval_connect_title, "Claude"))
        assertEquals("More modes", StringsXml.getText(R.string.mode_more))
    }

    @Test
    fun `a messaging tap shows the action and the wireframe request copy`() {
        val tap = ConfirmRequest("agent", "Claude", Tier.ACT, "receptor screen tap --text Send", null, RequestKind.MESSAGING_ACT,
            messagingAct = MessagingAct.Tap("Chat", chat = "Sam", typedText = "Hello", element = "Send"))
        assertEquals("Claude wants to tap Send in Chat", title(RequestTitle.Confirmation(tap)))
        assertEquals("Leaves this phone", shownFor(R.string.approval_band_leaves_phone))
        assertEquals("Asked by", shownFor(R.string.approval_asked_by))
        assertEquals("Chat", shownFor(R.string.approval_chat))
        assertEquals("Typed", shownFor(R.string.approval_typed))
        assertEquals("Check this is what you asked for.", shownFor(R.string.approval_warning_check))
        assertEquals("1:32 left to answer", shownFor(R.string.approval_clock_says_no, "1", "32"))
        assertEquals("Approve with fingerprint", shownFor(R.string.approval_approve_with_fingerprint))
        assertEquals("Don't allow", shownFor(R.string.approval_dont_allow))
        assertEquals("Something wrong? Pause", shownFor(R.string.approval_pause))
    }

    @Test
    fun `the request resources word reads, views and app allowance plainly`() {
        val read = ConfirmRequest("agent", "Claude", Tier.READ, "receptor notif list", null, RequestKind.STEP,
            description = Description(shownFor(R.string.approval_read_notifications)))
        val fix = read.copy(action = "receptor loc fix", description = Description(shownFor(R.string.approval_check_location)))
        val view = read.copy(action = "view /tmp/notes.txt", description = null, viewPath = "/tmp/notes.txt")
        assertEquals("Claude wants to read your notifications", title(RequestTitle.Confirmation(read)))
        assertEquals("Claude wants to check your location", title(RequestTitle.Confirmation(fix)))
        assertEquals("Claude wants to look at notes.txt", title(RequestTitle.Confirmation(view)))
        assertEquals("Let agents work in Chat?", title(RequestTitle.AppAllowance("Chat")))
    }

    @Test
    fun `allowing an app on the phone uses the request's words and the remove button's verb`() {
        assertEquals("Let agents work in Chat", shownFor(R.string.abilities_allow_app, "Chat"))
        assertEquals("Let agents work in Chat until you remove it from allowed apps?", shownFor(R.string.abilities_allow_ask, "Chat"))
        assertEquals("Remove from allowed apps", shownFor(R.string.abilities_take_off_list))
    }

    private fun title(input: RequestTitle) = input.toRequestText { id, args -> shownFor(id, *args.toTypedArray()) }
}
