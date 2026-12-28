package receptor.core.modules.pin

import receptor.core.apps.SystemPackages
import receptor.core.modules.ModuleAbility.Tier
import receptor.core.modules.ModuleProtocol
import receptor.core.modules.screen.Bounds
import receptor.core.modules.screen.Field
import receptor.core.modules.screen.Node
import receptor.core.modules.screen.NodeFlag
import receptor.core.modules.screen.Window
import receptor.core.modules.screen.WindowType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class PinCallTest {
    @Test fun typePinUsesOnlyAPlaceAndTheSinkAloneReceivesDigits() {
        val call = PinCall.TYPE_PIN
        assertEquals(6, call.code)
        assertEquals("""{"place":"$PLACE"}""", call.encodeRequest(PinRequest.Release(PLACE)))
        assertEquals("{}", call.encodeReply(PinReply.Empty))
        val digits = """{"pin":"0325"}"""
        val pin = PinSink.parse(digits)
        assertEquals(digits, PinSink.encode(pin))
        assertEquals("[PIN]", pin.toString())
        assertFailsWith<IllegalArgumentException> { PinSink.parse("""{"pin":325}""") }
        assertFailsWith<IllegalArgumentException> { PinSink.parse("""{"pin":"bad"}""") }
    }

    @Test fun findsAPlaceUsingTheKeyboardAndReturnsKeysInDigitOrder() {
        val nodes = listOf(field()) + PinLimits.digits.reversed().map { digit ->
            Node(digit.digitToInt() + 2, null, KEYBOARD, BOUNDS, setOf(NodeFlag.VISIBLE), text = "$digit")
        }
        val request = PinRequest.FindPlace(APP, nodes, listOf(window(APP), window(KEYBOARD, 2, WindowType.INPUT_METHOD)))
        val decoded = PinCall.FIND_PIN_PLACE.parseRequest(PinCall.FIND_PIN_PLACE.encodeRequest(request))
        val place = assertNotNull(PinPlacement.find(decoded))
        val reply = PinReply.Place(place.field.toField(), place.keys.map(Node::id), "My app PIN", true, PLACE)
        val answer = PinCall.FIND_PIN_PLACE.parseReply(PinCall.FIND_PIN_PLACE.encodeReply(reply))
        assertEquals(field().toField(), answer.field)
        assertEquals((2..11).toList(), answer.keys)
    }

    @Test fun anIncompleteKeypadFallsBackToAnEditablePasswordField() {
        val request = PinRequest.FindPlace(APP, listOf(field(), field(2).copy(text = "1", flags = setOf(NodeFlag.VISIBLE))), listOf(window(APP)))
        assertEquals(emptyList(), assertNotNull(PinPlacement.find(request)).keys)
    }

    @Test fun aFocusedNonPasswordInputRefusesTheOtherPasswordField() {
        val focus = field(2).copy(flags = setOf(NodeFlag.VISIBLE, NodeFlag.EDITABLE, NodeFlag.FOCUSED))
        val request = PinRequest.FindPlace(APP, listOf(field(), focus), listOf(window(APP)))
        assertNull(PinPlacement.find(request))
    }

    @Test fun lockScreenRecognisesSystemUiKeys() {
        val pkg = SystemPackages.SYSTEM_UI
        val display = field().copy(packageName = pkg, res = "$pkg:id/pinEntry", flags = setOf(NodeFlag.VISIBLE))
        val keys = PinLimits.digits.map { digit ->
            Node(digit.digitToInt() + 2, null, pkg, BOUNDS, setOf(NodeFlag.VISIBLE), res = "$pkg:id/key$digit")
        }
        val place = assertNotNull(PinPlacement.find(PinRequest.FindPlace(pkg, listOf(display) + keys, listOf(window(pkg)))))
        assertEquals(display, place.field)
        assertEquals(keys, place.keys)
    }

    @Test fun boundsAndTypesAreCheckedOnEveryPayload() {
        assertFailsWith<IllegalArgumentException> { PinCall.TYPE_PIN.parseRequest("""{"place":4}""") }
        assertFailsWith<IllegalArgumentException> { PinRequest.Release("a".repeat(PinLimits.PLACE_MAX_CHARS + 1)) }
        assertFailsWith<IllegalArgumentException> {
            PinCall.TYPE_PIN.parseRequest("""{"place":"$PLACE","ignored":"${"a".repeat(ModuleProtocol.REQUEST_MAX_BYTES)}"}""")
        }
        assertFailsWith<IllegalArgumentException> {
            PinCall.TYPE_PIN.parseReply("""{"ignored":"${"a".repeat(ModuleProtocol.REPLY_MAX_BYTES)}"}""")
        }
        assertFailsWith<IllegalArgumentException> { PinRequest.FindPlace(APP, listOf(field(), field()), listOf(window(APP))) }
        assertFailsWith<IllegalArgumentException> { PinReply.Place(Field(null, null, BOUNDS), listOf(1), "PIN", false, PLACE) }
        assertFailsWith<IllegalArgumentException> { PinRequest.Forget("not-a-package") }
        assertFailsWith<IllegalArgumentException> {
            PinRequest.FindPlace(PinTarget.LOCK_SCREEN, emptyList(), listOf(window(PinTarget.LOCK_SCREEN)))
        }
    }

    @Test fun canForgetTheLockScreenOrAnApp() {
        for (target in listOf(PinTarget.LOCK_SCREEN, APP)) {
            val request = PinCall.FORGET_PIN.parseRequest("""{"target":"$target"}""")
            assertEquals(target, request.target)
            assertEquals("""{"target":"$target"}""", PinCall.FORGET_PIN.encodeRequest(request))
        }
        assertEquals("{}", PinCall.FORGET_PIN.encodeReply(PinReply.Empty))
    }

    @Test fun listsPinsWithTargetsAndTheAskSettingOnly() {
        val call = PinCall.LIST_PINS
        assertEquals("{}", call.encodeRequest(PinRequest.ListPins))
        assertEquals(PinRequest.ListPins, call.parseRequest("{}"))
        val json = """{"pins":[{"target":"lock_screen","ask":false},{"target":"example.app","ask":true}]}"""
        val reply = call.parseReply(json)
        assertEquals(listOf(PinTarget.LOCK_SCREEN, APP), reply.pins.map { it.target })
        assertEquals(listOf(false, true), reply.pins.map { it.ask })
        assertEquals(json, call.encodeReply(reply))
        assertEquals(Tier.READ, call.tier)
        assertEquals(5, call.code)
    }

    @Test fun aPinListIsBoundedAndHoldsOnlyValidDistinctTargets() {
        val call = PinCall.LIST_PINS
        fun reply(targets: List<String>) = targets.joinToString(",", """{"pins":[""", """]}""") { """{"target":"$it","ask":true}""" }
        call.parseReply(reply((1..PinLimits.MAX_SAVED_PINS).map { "example.app$it" }))
        assertFailsWith<IllegalArgumentException> { call.parseReply(reply((1..PinLimits.MAX_SAVED_PINS + 1).map { "example.app$it" })) }
        assertFailsWith<IllegalArgumentException> { call.parseReply(reply(listOf(APP, APP))) }
        assertFailsWith<IllegalArgumentException> { call.parseReply(reply(listOf("not-a-package"))) }
        assertFailsWith<IllegalArgumentException> { call.parseReply("""{"pins":[{"target":"example.app"}]}""") }
    }

    private fun field(id: Int = 1) = Node(id, null, APP, BOUNDS, setOf(NodeFlag.VISIBLE, NodeFlag.PASSWORD, NodeFlag.EDITABLE))

    private fun window(pkg: String, id: Int = 1, type: WindowType = WindowType.APPLICATION) =
        Window(id, type, pkg, true, emptyList(), emptyList())

    companion object {
        private const val APP = "example.app"
        private const val KEYBOARD = "example.keyboard"
        private const val PLACE = "example-place"
        private val BOUNDS = Bounds(0, 0, 10, 10)
    }
}
