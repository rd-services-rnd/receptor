package receptor.core.wire

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import receptor.core.cli.Reason
import receptor.core.sandbox.NoSandbox
import receptor.core.sandbox.SandboxSlot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CallGrantReplyTest {
    @Test fun aGrantToRunInASandboxCarriesItsSlotAcrossTheWire() {
        val reply = CallGrantReply.Granted("rc_1", CallTarget.Sandbox(SandboxSlot.ONLINE3))
        assertEquals("""{"grant":"rc_1","exec_mode":"shell","slot":"online3"}""", reply.toWire().toString())
        assertEquals(reply, CallGrantReply.parse(reply.toWire()))
    }

    @Test fun aGrantForOneReceptorCommandHasNoSlot() {
        val reply = CallGrantReply.Granted("rc_1", CallTarget.Receptor)
        assertEquals("""{"grant":"rc_1","exec_mode":"receptor"}""", reply.toWire().toString())
        assertEquals(reply, CallGrantReply.parse(reply.toWire()))
    }

    @Test fun aRefusalCarriesItsReasonAndText() {
        val reply = CallGrantReply.buildRefused(NoSandbox.buildRefusal("Sam", "Claude"))
        assertEquals(Reason.NO_SANDBOX, reply.reason)
        assertEquals("receptor: no-sandbox: No sandbox is available for Claude.\nhint: Sam can check Settings → Modules in Receptor and install any missing sandbox APKs.\n", reply.text)
        assertEquals(reply, CallGrantReply.parse(reply.toWire()))
    }

    @Test fun aShellGrantWithoutAKnownSlotOrAnUnknownRefusalIsUnreadable() {
        val shell = CallGrantReply.Granted("rc_1", CallTarget.Sandbox(SandboxSlot.OFFLINE1)).toWire()
        assertNull(CallGrantReply.parse(JsonObject(shell - CallGrantReply.SLOT)))
        assertNull(CallGrantReply.parse(JsonObject(shell + (CallGrantReply.SLOT to JsonPrimitive("offline9")))))
        assertNull(CallGrantReply.parse(JsonObject(mapOf(CallGrantReply.REFUSED to JsonPrimitive("strange"), CallGrantReply.TEXT to JsonPrimitive("x")))))
    }

    @Test fun aReplyWhoseFieldsAreNotTextIsUnreadable() {
        val shell = CallGrantReply.Granted("rc_1", CallTarget.Sandbox(SandboxSlot.OFFLINE1)).toWire()
        assertNull(CallGrantReply.parse(JsonObject(shell + (CallGrantReply.GRANT to JsonPrimitive(1)))))
        assertNull(CallGrantReply.parse(JsonObject(shell + (CallGrantReply.GRANT to kotlinx.serialization.json.JsonNull))))
        val refused = CallGrantReply.Refused(Reason.NO_SANDBOX, "x").toWire()
        assertNull(CallGrantReply.parse(JsonObject(refused + (CallGrantReply.TEXT to JsonPrimitive(true)))))
        assertNull(CallGrantReply.parse(kotlinx.serialization.json.JsonNull))
    }
}
