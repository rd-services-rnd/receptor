package receptor.core.policy

import receptor.core.changes.ItemChangeKind
import receptor.core.cli.Description
import receptor.core.cli.Tier
import receptor.core.policy.RequestTitle.Format
import kotlin.test.Test
import kotlin.test.assertEquals

class RequestTitleTest {
    @Test fun `an outbound text uses the command description`() {
        assertTitle(Format.ACTION, listOf("Claude", "send a text"), confirmation(
            RequestKind.OUTBOUND, Tier.OUTBOUND, "receptor sms send --to Sam hello", Description("Send a text"),
        ))
    }

    @Test fun `an action that always asks starts with the agent name`() {
        assertTitle(Format.ACTION, listOf("Claude", "update Receptor"), confirmation(
            RequestKind.ALWAYS, Tier.OUTBOUND, "receptor update install --file update.apk", Description("Update Receptor"),
        ))
    }

    @Test fun `steps use the command descriptions for notification reads and location checks`() {
        assertTitle(Format.ACTION, listOf("Claude", "read your notifications"), confirmation(
            RequestKind.STEP, Tier.READ, "receptor notif list", Description("Read your notifications"),
        ))
        assertTitle(Format.ACTION, listOf("Claude", "check your location"), confirmation(
            RequestKind.STEP, Tier.READ, "receptor loc fix", Description("Check your location"),
        ))
    }

    @Test fun `a step without a description names the exact command`() {
        val line = "receptor events list --limit 3"
        assertTitle(Format.RUN_COMMAND, listOf("Claude", line), confirmation(RequestKind.STEP, Tier.READ, line))
    }

    @Test fun `a view uses only the name of the file`() {
        val path = "/home/claude/some notes.txt"
        val request = confirmation(RequestKind.STEP, Tier.READ, "view $path").request.copy(viewPath = path)
        assertTitle(Format.LOOK_AT_FILE, listOf("Claude", "some notes.txt"), RequestTitle.Confirmation(request))
    }

    @Test fun `a messaging tap names its element and app when the element has a label`() {
        val tap = confirmation(RequestKind.MESSAGING_ACT, Tier.ACT, "receptor screen tap --text Send").request
        val act = MessagingAct.Tap("Chat", chat = null, typedText = null, element = "Send")
        assertTitle(Format.TAP_ELEMENT, listOf("Claude", "Send", "Chat"), RequestTitle.Confirmation(tap.copy(messagingAct = act)))
        assertTitle(Format.TAP_IN_APP, listOf("Claude", "Chat"), RequestTitle.Confirmation(tap.copy(messagingAct = act.copy(element = null))))
    }

    @Test fun `a messaging type names the app and leaves the text in the details`() {
        val type = confirmation(RequestKind.MESSAGING_ACT, Tier.ACT, "receptor screen type hello --into Message").request
        val act = MessagingAct.Type("Chat", chat = "Sam", typedText = "hello")
        assertTitle(Format.TYPE_IN_APP, listOf("Claude", "Chat"), RequestTitle.Confirmation(type.copy(messagingAct = act)))
    }

    @Test fun `an app allowance is for all agents`() {
        assertTitle(Format.APP_ALLOWANCE, listOf("Chat"), RequestTitle.AppAllowance("Chat"))
    }

    @Test fun `a batch summarises its outbound steps`() {
        val text = Description("Send a text", listOf("To" to "Sam"))
        val request = confirmation(RequestKind.OUTBOUND, Tier.OUTBOUND, "receptor batch").request.copy(
            steps = listOf(RequestStep(1, text, "receptor sms send --to Sam Hello"), RequestStep(2, text, "receptor sms send --to Sam Goodbye")),
        )
        assertTitle(Format.ACTION, listOf("Claude", "send 2 texts: to Sam"), RequestTitle.Confirmation(request))
    }

    @Test fun `a view of a folder uses the folder name and the root keeps its path`() {
        assertEquals("Download", viewTitleName("/sdcard/Download/"))
        assertEquals("/", viewTitleName("/"))
    }

    @Test fun `a batch of one step names one thing with its verb`() {
        assertEquals("send a text: to Sam", batchAction(text("Sam")))
        assertEquals("make a call: to Sam", batchAction(Description("Make a call", listOf("To" to "Sam"))))
        assertEquals("share a shared file", batchAction(Description("Share a file")))
        assertEquals("run a command", batchAction(Description("Add a trigger")))
        assertEquals("run a command", batchAction(null))
    }

    @Test fun `a batch of one kind counts its steps`() {
        assertEquals("make 2 calls: to Sam", batchAction(Description("Make a call", listOf("To" to "Sam")), Description("Make a call", listOf("To" to "Sam"))))
        assertEquals("send 2 answers", batchAction(Description("Answer a notification"), Description("Answer a notification")))
        assertEquals("share 2 shared files", batchAction(Description("Share a file"), Description("Share a file")))
        assertEquals("run 2 commands", batchAction(null, null))
        val changes = listOf(Description("Add a contact", change = ItemChangeKind.ADD), Description("Delete an event", change = ItemChangeKind.DELETE))
        assertEquals("make 2 changes", batchAction(*changes.toTypedArray()))
    }

    @Test fun `a batch names up to three people without their numbers and counts the rest`() {
        assertEquals("send 2 texts: to Sam and Alex", batchAction(text("Sam +61 400 000 001"), text("Alex +61 400 000 002")))
        assertEquals("send 3 texts: to Sam, Alex and Kim", batchAction(text("Sam"), text("Alex"), text("Kim")))
        assertEquals("send 5 texts: to Sam, Alex, Kim and 2 more", batchAction(text("Sam"), text("Alex"), text("Kim"), text("Jo"), text("Lee")))
    }

    @Test fun `a batch of several kinds counts everything and lists each kind`() {
        val call = Description("Make a call", listOf("To" to "Alex"))
        assertEquals("do 3 things: 2 texts (to Sam) and a call (to Alex)", batchAction(text("Sam"), text("Sam"), call))
        assertEquals("do 3 things: a text (to Sam), a call (to Alex) and a command", batchAction(text("Sam"), call, null))
    }

    private fun text(to: String) = Description("Send a text", listOf("To" to to))

    private fun batchAction(vararg steps: Description?): String {
        val request = confirmation(RequestKind.OUTBOUND, Tier.OUTBOUND, "receptor batch").request.copy(steps = steps.mapIndexed { i, step -> RequestStep(i + 1, step, "receptor step") })
        return RequestTitle.Confirmation(request).toText { _, args -> args.last() }
    }

    private fun viewTitleName(path: String): String {
        val request = confirmation(RequestKind.STEP, Tier.READ, "view $path").request.copy(viewPath = path)
        return RequestTitle.Confirmation(request).toText { _, args -> args.last() }
    }

    private fun confirmation(kind: RequestKind, tier: Tier, line: String, description: Description? = null) =
        RequestTitle.Confirmation(ConfirmRequest("c1", "Claude", tier, line, null, kind, description))

    private fun assertTitle(expectedFormat: Format, expectedArgs: List<String>, title: RequestTitle) {
        assertEquals("title", title.toText { format, args ->
            assertEquals(expectedFormat, format)
            assertEquals(expectedArgs, args)
            "title"
        })
    }
}
