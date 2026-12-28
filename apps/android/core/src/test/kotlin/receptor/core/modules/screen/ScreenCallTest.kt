package receptor.core.modules.screen

import receptor.core.cli.Reason
import receptor.core.modules.ModuleProtocol
import receptor.core.modules.screen.ScreenReply as Reply
import receptor.core.modules.screen.ScreenRequest as Request
import receptor.core.modules.screen.ScreenReply.SetupStatus.AvoidList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ScreenCallTest {
    private val pkg = "example.screen"
    private val bounds = Bounds(0, 0, 200, 200)
    private val node = Node(1, null, pkg, bounds, setOf(NodeFlag.EDITABLE))
    private val ref = NodeRef("current", node.id)
    private val window = Window(1, WindowType.APPLICATION, pkg, true, listOf("en-GB"), listOf("Visible"))
    private val match = Reply.Match(ref.snapshotId, node)
    private val selector = Selector(res = "example.screen:id/text")

    @Test fun preparationRequiresOneSnapshotAndDistinctKeysSeparateFromTheField() {
        val keys = (2..11).map { NodeRef(ref.snapshotId, it) }
        checkRoundTrip(ScreenCall.PREPARE_PIN, Request.PreparePin(pkg, ref, keys), Reply.Empty)
        checkRoundTrip(ScreenCall.PREPARE_PIN, Request.PreparePin(pkg, ref, emptyList()), Reply.Empty)
        for (other in listOf(ref, keys.first(), NodeRef("previous", 11))) {
            assertFailsWith<IllegalArgumentException> { Request.PreparePin(pkg, ref, keys.dropLast(1) + other) }
        }
        assertFailsWith<IllegalArgumentException> { Request.PreparePin(pkg, ref, keys.dropLast(1)) }
    }

    @Test fun everyReadCallAndReplyRoundTrips() {
        checkRoundTrip(ScreenCall.SNAPSHOT, Request.Snapshot(pkg), Reply.Snapshot(ref.snapshotId, listOf(node), listOf(window)))
        checkRoundTrip(ScreenCall.FIND, Request.Find(pkg, selector), match)
        checkRoundTrip(ScreenCall.WAIT_FOR, Request.WaitFor(pkg, selector, 400, false), Reply.WaitFor(match))
        checkRoundTrip(ScreenCall.WAIT_FOR, Request.WaitFor(pkg, selector, 400, true), Reply.WaitFor(null))
        checkRoundTrip(ScreenCall.FRONT_APP, Request.Empty, Reply.FrontApp(null))
        checkRoundTrip(ScreenCall.WATCH, Request.Empty, Reply.Empty)
        checkRoundTrip(
            ScreenCall.SCREENSHOT, Request.TargetApp(pkg),
            Reply.Screenshot(200, 200, listOf(window.copy(fields = listOf(node.toField())))),
        )
        assertEquals(1_400L, ScreenCall.WAIT_FOR.timeoutMs(Request.WaitFor(pkg, selector, 400, true)))
    }

    @Test fun `the setup status names no app and says which version it is`() {
        val op = ScreenCall.SETUP_STATUS
        for ((state, word) in mapOf(AvoidList.SAVED to "saved", AvoidList.NOT_SAVED to "not_saved", AvoidList.UNREADABLE to "unreadable")) {
            val json = """{"version":1,"avoidList":"$word"}"""
            assertEquals(json, op.encodeReply(Reply.SetupStatus(1, state)))
            assertEquals(Reply.SetupStatus(1, state), op.parseReply(json, Request.Empty))
        }
        listOf("""{"version":2,"avoidList":"saved"}""", """{"version":1,"avoidList":"other"}""", "{}").forEach {
            assertFailsWith<Exception> { op.parseReply(it, Request.Empty) }
        }
    }

    @Test fun approvedAppLaunchHasItsOwnTransaction() {
        val op = ScreenCall.entries.single { it.key == "open_activity" }
        assertEquals(15, op.code)
        assertEquals(pkg, (op.parseRequest("""{"package":"$pkg"}""") as Request.TargetApp).packageName)
    }

    @Test fun actingLabelsDiscardHiddenCharactersAndKeepWholeCodePoints() {
        assertEquals(null, Request.ShowActing.findDisplayName("\u200b\ue000\u202e\u0000"))
        assertEquals("Demo", Request.ShowActing.findDisplayName("\u202eDe\u0000m\u200bo"))
        assertEquals("a".repeat(63) + "📱", Request.ShowActing.findDisplayName("a".repeat(63) + "📱x"))
        assertEquals("a".repeat(64), Request.ShowActing.findDisplayName("a".repeat(65)))
    }

    @Test fun actingLabelIsOptionalBoundedAndOnlyShownWhileActive() {
        val op = ScreenCall.SHOW_ACTING
        val named = """{"package":"example.screen","active":true,"agentName":"Demo"}"""
        assertEquals(named, op.encodeRequest(op.parseRequest(named)))
        val unnamed = """{"package":"example.screen","active":true}"""
        assertEquals(unnamed, op.encodeRequest(op.parseRequest(unnamed)))
        for (label in listOf("", "a".repeat(65), "line\nnext", "a\u202eb")) {
            assertFailsWith<IllegalArgumentException> { op.parseRequest(named.replace("Demo", label)) }
        }
        assertFailsWith<IllegalArgumentException> {
            op.parseRequest("""{"package":null,"active":false,"agentName":"Demo"}""")
        }
    }

    @Test fun everyActCallAndReplyRoundTrips() {
        checkRoundTrip(ScreenCall.OPEN_ACTIVITY, Request.TargetApp(pkg), Reply.Empty)
        checkRoundTrip(ScreenCall.OPEN_CAPTURE, Request.Empty, Reply.Empty)
        checkRoundTrip(ScreenCall.PRESS, Request.Press(pkg, Point(1, 2), PressKind.TAP), Reply.Empty)
        checkRoundTrip(ScreenCall.PRESS, Request.Press(pkg, ref, PressKind.SCROLL_FORWARD), Reply.Empty)
        checkRoundTrip(ScreenCall.GESTURE, Request.Gesture(pkg, listOf(Point(1, 2), Point(3, 4)), 500), Reply.Empty)
        checkRoundTrip(ScreenCall.TYPE, Request.Type(pkg, ref, "hello", true), Reply.Empty)
        for (key in ScreenKey.entries) checkRoundTrip(ScreenCall.KEY, Request.Key(pkg, key), Reply.Empty)
        checkRoundTrip(ScreenCall.SHOW_ACTING, Request.ShowActing(pkg, true), Reply.Empty)
        checkRoundTrip(ScreenCall.SHOW_ACTING, Request.ShowActing(null, false), Reply.Empty)
    }

    @Test fun boundaryRejectsWrongTypesInvalidTargetsAndInconsistentReplies() {
        assertFailsWith<IllegalArgumentException> {
            ScreenCall.WAIT_FOR.parseRequest("""{"package":"$pkg","selector":{"text":"Name"},"timeoutMs":"20","gone":false}""")
        }
        assertFailsWith<IllegalArgumentException> {
            ScreenCall.PRESS.parseRequest("""{"package":"$pkg","target":{"x":0,"y":1,"id":2},"kind":"tap"}""")
        }
        assertFailsWith<IllegalArgumentException> {
            ScreenCall.PRESS.parseRequest("""{"package":"$pkg","target":{"x":0,"y":1},"kind":"scroll_forward"}""")
        }
        assertFailsWith<IllegalArgumentException> {
            ScreenCall.SCREENSHOT.parseReply("""{"width":200,"height":200,"windows":[]}""", Request.TargetApp(pkg))
        }
        assertFailsWith<IllegalArgumentException> {
            val different = Reply.Match(ref.snapshotId, node.copy(packageName = "example.other"))
            ScreenCall.FIND.parseReply(ScreenCall.FIND.encodeReply(different), Request.Find(pkg, selector))
        }
        assertFailsWith<IllegalArgumentException> {
            Reply.Snapshot(ref.snapshotId, listOf(node.copy(parent = 2)), listOf(window))
        }
    }

    @Test fun wireCapsApplyToBytesAndUnknownFields() {
        val oversized = "é".repeat(65_536)
        assertFailsWith<IllegalArgumentException> { ScreenCall.FRONT_APP.parseRequest("""{"extra":"$oversized"}""") }
        assertFailsWith<IllegalArgumentException> {
            ScreenCall.FRONT_APP.parseReply("""{"package":null,"extra":"$oversized"}""", Request.Empty)
        }
        assertFailsWith<IllegalArgumentException> { ScreenEvent.FRONT_CHANGED.parse("""{"package":null,"extra":"$oversized"}""") }
        assertFailsWith<IllegalArgumentException> { ScreenEvent.FRONT_CHANGED.parse("""{"package":null,"package":"$pkg"}""") }
        assertEquals(pkg, ScreenEvent.FRONT_CHANGED.parse(ScreenEvent.FRONT_CHANGED.encode(Reply.FrontApp(pkg))).packageName)
        assertEquals(Reply.Empty, ScreenEvent.ACTING_STOPPED.parse("{}"))
    }

    @Test fun snapshotIncludesOnlyAdmittedAppNodesByDefaultAndOnlyAddsInputMethodNodesWhenAsked() {
        val keyboard = Window(2, WindowType.INPUT_METHOD, "example.keyboard", false, emptyList(), emptyList())
        val overlay = Window(3, WindowType.SYSTEM, "example.overlay", false, emptyList(), emptyList())
        val args = """{"package":"$pkg"}"""
        val withKeyboard = """{"package":"$pkg","keyboard":true}"""
        val call = ScreenCall.SNAPSHOT
        val requested = call.parseRequest(withKeyboard)
        assertEquals(withKeyboard, call.encodeRequest(requested))
        val keyboardNode = node.copy(id = 2, packageName = checkNotNull(keyboard.packageName))
        val facts = listOf(window, keyboard, overlay)
        val encoded = call.encodeReply(Reply.Snapshot(ref.snapshotId, listOf(node, keyboardNode), facts))
        assertEquals(listOf(node, keyboardNode), call.parseReply(encoded, requested).nodes)
        assertFailsWith<IllegalArgumentException> { call.parseReply(encoded, call.parseRequest(args)) }
        assertFailsWith<IllegalArgumentException> {
            val foreignNode = keyboardNode.copy(id = 3, packageName = checkNotNull(overlay.packageName))
            val reply = Reply.Snapshot(ref.snapshotId, listOf(node, keyboardNode, foreignNode), facts)
            call.parseReply(call.encodeReply(reply), requested)
        }
    }

    @Test fun keyboardIsAnOptionalBooleanAndKeepsTheSnapshotLimits() {
        val call = ScreenCall.SNAPSHOT
        val defaultRequest = """{"package":"$pkg"}"""
        assertEquals(defaultRequest, call.encodeRequest(call.parseRequest("""{"package":"$pkg","keyboard":false}""")))
        for (wrong in listOf("null", "1", "\"true\"")) {
            assertFailsWith<IllegalArgumentException> { call.parseRequest("""{"package":"$pkg","keyboard":$wrong}""") }
        }
        assertFailsWith<IllegalArgumentException> {
            val oversized = " ".repeat(ModuleProtocol.REQUEST_MAX_BYTES)
            call.parseRequest("""{"package":"$pkg","keyboard":true}$oversized""")
        }
        assertFailsWith<IllegalArgumentException> {
            val nodes = List(ScreenLimits.SNAPSHOT_MAX_NODES + 1) { index -> node.copy(id = index + 1) }
            Reply.Snapshot(ref.snapshotId, nodes, listOf(window))
        }
    }

    @Test fun secretIsOptionalAndOnlyAcceptsBooleans() {
        val call = ScreenCall.TYPE
        val type = """{"package":"$pkg","target":{"snapshotId":"current","id":1},"text":"example","append":false"""
        val defaultRequest = "$type}"
        assertEquals(defaultRequest, call.encodeRequest(call.parseRequest("$type,\"secret\":false}")))
        val secretRequest = "$type,\"secret\":true}"
        assertEquals(secretRequest, call.encodeRequest(call.parseRequest(secretRequest)))
        for (wrong in listOf("null", "1", "\"true\"")) {
            assertFailsWith<IllegalArgumentException> { call.parseRequest("$type,\"secret\":$wrong}") }
        }
        assertEquals("{}", call.encodeReply(Reply.Empty))
    }

    @Test fun secretTypingKeepsTheTextAndRequestLimits() {
        val call = ScreenCall.TYPE
        fun request(text: String) =
            """{"package":"$pkg","target":{"snapshotId":"current","id":1},"text":"$text","append":false,"secret":true}"""
        val text = "🪶".repeat(ScreenLimits.TYPE_TEXT_MAX_CODE_POINTS)
        assertEquals(text, call.parseRequest(request(text)).text)
        assertFailsWith<IllegalArgumentException> { call.parseRequest(request(text + "🪶")) }
        assertFailsWith<IllegalArgumentException> {
            call.parseRequest(request(text) + " ".repeat(ModuleProtocol.REQUEST_MAX_BYTES))
        }
    }

    @Test fun refusalsKeepTheExistingCliReasons() {
        val expected = listOf(null, Reason.FAILED, Reason.NOT_FOUND, Reason.AMBIGUOUS, Reason.FAILED, Reason.BUSY, Reason.UNAVAILABLE, null)
        assertEquals(expected, ScreenRefusal.entries.map { it.toFailure().refusal })
        for (refusal in ScreenRefusal.entries) {
            assertEquals(refusal, ScreenRefusal.parse(refusal.encode()))
            assertEquals(refusal.exit, refusal.toFailure().code)
        }
    }

    private fun <Q : Request, A : Reply> checkRoundTrip(call: ScreenCall<Q, A>, request: Q, reply: A) {
        val encodedRequest = call.encodeRequest(request)
        val encodedReply = call.encodeReply(reply)
        val decodedRequest = call.parseRequest(encodedRequest)
        assertEquals(encodedRequest, call.encodeRequest(decodedRequest))
        assertEquals(encodedReply, call.encodeReply(call.parseReply(encodedReply, decodedRequest)))
    }
}
