package receptor.core.protocol

import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import receptor.core.modules.ModuleInterface
import receptor.core.sandbox.CodeRuntimeCall
import receptor.core.sandbox.SandboxCall
import receptor.core.wire.EgressHostCall
import receptor.core.sandbox.SandboxEgress
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ProtocolRuntimeTest {
    private val interfaces = ProtocolFiles.getObject("modules.json").getValue("interfaces").jsonObject

    @Test fun codeRuntimeCallsUseTheirOwnRangeAndFields() {
        val runtime = interfaces.getValue(ModuleInterface.Standard.CODE.version.key).jsonObject.getValue("runtime").jsonObject
        assertEquals(CodeRuntimeCall.SERVICE, runtime.string("service"))
        val range = runtime.getValue("codeRange").jsonObject
        assertEquals(CodeRuntimeCall.FIRST_CODE, range.number("min"))
        assertEquals(CodeRuntimeCall.LAST_CODE, range.number("max"))
        val calls = runtime.getValue("calls").jsonObject
        assertEquals(CodeRuntimeCall.entries.map { it.key }.toSet(), calls.keys)
        for (call in CodeRuntimeCall.entries) {
            val wire = calls.getValue(call.key).jsonObject
            assertEquals(call.code, wire.number("code"))
            assertTrue(call.code in CodeRuntimeCall.FIRST_CODE..CodeRuntimeCall.LAST_CODE)
            assertFalse(SandboxCall.entries.any { it.code == call.code })
        }
        val reserved = runtime.getValue("reservedCodes").jsonArray.map { it.jsonPrimitive.int }
        assertEquals(emptyList(), reserved.filter { CodeRuntimeCall.find(it) != null })
    }

    @Test fun runtimeLeasesUseTheSlotCallbackAndScopedHostCalls() {
        val runtime = interfaces.getValue(ModuleInterface.Standard.CODE.version.key).jsonObject.getValue("runtime").jsonObject
        val calls = runtime.getValue("calls").jsonObject
        val open = calls.getValue(CodeRuntimeCall.OPEN_EGRESS_LEASE.key).jsonObject
        val close = calls.getValue(CodeRuntimeCall.CLOSE_EGRESS_LEASE.key).jsonObject
        assertEquals(setOf("slot", "uid", "assignment"), open.getValue("request").jsonObject.keys)
        assertEquals(SandboxEgress.CALLBACK_DESCRIPTOR, open.string("reply"))
        assertEquals(setOf("slot", "assignment"), close.getValue("request").jsonObject.keys)
        val host = runtime.getValue("egressHostCallback").jsonObject
        assertEquals(EgressHostCall.DESCRIPTOR, host.string("descriptor"))
        val callbacks = host.getValue("calls").jsonObject
        assertEquals(EgressHostCall.entries.associate { it.key to it.code }, callbacks.mapValues { it.value.jsonObject.number("code") })
        assertEquals(setOf("host", "port", "command", "call"), callbacks.getValue(EgressHostCall.ASK.key).jsonObject.getValue("request").jsonObject.keys)
    }
}
