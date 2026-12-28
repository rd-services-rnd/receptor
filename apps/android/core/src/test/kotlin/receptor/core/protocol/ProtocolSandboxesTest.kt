package receptor.core.protocol

import kotlinx.serialization.descriptors.elementNames
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import receptor.core.files.ViewOutcome
import receptor.core.sandbox.SandboxBinder
import receptor.core.sandbox.SandboxCall
import receptor.core.sandbox.SandboxRunFrame
import receptor.core.sandbox.SandboxSlot
import receptor.core.wire.Wire
import kotlin.test.Test
import kotlin.test.assertEquals

class ProtocolSandboxesTest {
    private val file = ProtocolFiles.getObject("sandboxes.json")

    @Test fun sandboxRoutingNamesArePinned() {
        val routing = file.getValue("routing").jsonObject
        val slot = SandboxSlot.OFFLINE1
        val grant = routing.getValue("grant").jsonObject
        fun keys(name: String) = grant.getValue(name).jsonArray.map { it.jsonPrimitive.content }
        val front = receptor.core.wire.CallGrantReply.Granted("call", receptor.core.wire.CallTarget.Receptor)
        val sandbox = receptor.core.wire.CallGrantReply.Granted("call", receptor.core.wire.CallTarget.Sandbox(slot))
        val refused = receptor.core.wire.CallGrantReply.Refused(receptor.core.cli.Reason.NO_SANDBOX, "Refused")
        assertEquals(receptor.core.wire.BrokerMethod.GRANT_CREATE.key, grant.getValue("method").jsonPrimitive.content)
        assertEquals(front.toWire().keys.toList(), keys("front"))
        assertEquals(sandbox.toWire().keys.toList(), keys("sandbox"))
        assertEquals(refused.toWire().keys.toList(), keys("refused"))
    }

    @Test fun theSandboxSlotsAreExactlyTheKeysPackagesAndInternetInTheProtocolFile() {
        val pinned = file.getValue("slots").jsonObject.mapValues { (_, slot) ->
            slot.jsonObject.getValue("package").jsonPrimitive.content to slot.jsonObject.getValue("internet").jsonPrimitive.boolean
        }
        val kept = SandboxSlot.entries.associate { it.key to (it.packageName to it.hasInternet) }
        assertEquals(pinned, kept)
    }

    @Test fun theFrontShellIsThePackageInTheProtocolFile() {
        assertEquals(file.getValue("front").jsonPrimitive.content, Wire.FRONT_SHELL_PACKAGE)
    }

    @Test fun aUsageAnswerHasTheFieldsInTheProtocolFile() {
        assertEquals(file.getValue("usageFields").jsonArray.map { it.jsonPrimitive.content }, receptor.core.sandbox.SandboxUsage.serializer().descriptor.elementNames.toList())
    }

    @Test fun theStoredKeysAndLimitsAreTheOnesInTheProtocolFile() {
        assertEquals(mapOf(
            "assignment" to receptor.core.prefs.StoredKey.Family.SANDBOX.toKey("").value,
            "retiring" to receptor.core.prefs.StoredKey.Family.SANDBOX_STOP.toKey("").value,
            "kept" to receptor.core.prefs.StoredKey.Family.SANDBOX_KEPT.toKey("").value,
            "limit" to receptor.core.prefs.StoredKey.Family.SANDBOX_LIMIT.toKey("").value,
            "prepared" to receptor.core.prefs.StoredKey.Family.SANDBOX_PREPARED.toKey("").value,
            "preparationTracked" to receptor.core.prefs.StoredKey.Fixed.SANDBOX_PREPARATION_TRACKED.value,
        ), file.getValue("storedKeys").jsonObject.mapValues { it.value.jsonPrimitive.content })
        assertEquals(receptor.core.sandbox.SandboxLimit.entries.map { it.key }, file.getValue("limits").jsonArray.map { it.jsonPrimitive.content })
    }

    private val binder = file.getValue("binder").jsonObject

    @Test fun theSandboxBinderNamesAreTheOnesInTheProtocolFile() {
        assertEquals(binder.getValue("descriptor").jsonPrimitive.content, SandboxBinder.DESCRIPTOR)
        assertEquals(binder.getValue("accepted").jsonPrimitive.int, SandboxBinder.ACCEPTED)
        assertEquals(binder.getValue("refused").jsonPrimitive.int, SandboxBinder.REFUSED)
    }

    @Test fun theSandboxCallsAreExactlyTheCodesAndShapesInTheProtocolFile() {
        val pinned = binder.getValue("calls").jsonObject.mapValues { (_, call) ->
            val o = call.jsonObject
            listOf(
                o.getValue("code").jsonPrimitive.int,
                o.getValue("takes_fd").jsonPrimitive.boolean,
                o.getValue("replies_json").jsonPrimitive.boolean,
                o.getValue("replies_fd").jsonPrimitive.boolean,
                o["takes_binder"]?.jsonPrimitive?.boolean ?: false,
            )
        }
        val kept = SandboxCall.entries.associate { it.key to listOf(it.code, it.takesFd, it.repliesJson, it.repliesFd, it.takesBinder) }
        assertEquals(pinned, kept)
    }

    @Test fun theEgressBinderConstantsAreTheOnesInTheProtocolFile() {
        val egress = binder.getValue("egress").jsonObject
        assertEquals(egress.getValue("callback_descriptor").jsonPrimitive.content, receptor.core.sandbox.SandboxEgress.CALLBACK_DESCRIPTOR)
        assertEquals(egress.getValue("pass_socket_code").jsonPrimitive.int, receptor.core.sandbox.SandboxEgress.PASS_SOCKET_CODE)
        assertEquals(egress.getValue("socket_relative_path").jsonPrimitive.content, receptor.core.sandbox.SandboxEgress.SOCKET_RELATIVE_PATH)
        assertEquals(egress.getValue("proxy_variable").jsonPrimitive.content, receptor.core.sandbox.SandboxEgress.ALL_PROXY_VAR)
    }

    @Test fun onlyTheWriteFileReplyCanReportAFilenameCollision() {
        val reply = binder.getValue("calls").jsonObject.getValue("write_file").jsonObject.getValue("file_already_exists").jsonPrimitive.int
        assertEquals(reply, SandboxBinder.FILE_ALREADY_EXISTS)
        for (call in SandboxCall.entries) {
            assertEquals(call == SandboxCall.WRITE_FILE, SandboxBinder.isFileCollision(call, reply))
            assertEquals(false, SandboxBinder.isFileCollision(call, SandboxBinder.REFUSED))
            assertEquals(false, SandboxBinder.isFileCollision(call, SandboxBinder.ACCEPTED))
        }
    }

    @Test fun aScriptTriggerAndAFileReplyNameTheSandboxByTheFieldsInTheProtocolFile() {
        val routing = file.getValue("routing").jsonObject
        val script = receptor.core.wire.TriggerRun.Script("run", "trigger", "name", "true", 1, "call", SandboxSlot.OFFLINE1, kotlinx.serialization.json.JsonObject(emptyMap()))
        assertEquals(SandboxSlot.OFFLINE1.key, script.toJson().getValue(routing.getValue("scriptTriggerSlot").jsonPrimitive.content).jsonPrimitive.content)
        val routed = receptor.core.wire.FileReply.buildShare("/file", receptor.core.wire.FileReply.Sandbox(SandboxSlot.OFFLINE1, "assignment")).keys
        val unrouted = receptor.core.wire.FileReply.buildShare("/file", null).keys
        assertEquals(routing.getValue("fileRouteFields").jsonArray.map { it.jsonPrimitive.content }, (routed - unrouted).toList())
    }

    @Test fun theRunFramesAndViewOutcomesAreTheTypesInTheProtocolFile() {
        fun names(key: String) = binder.getValue(key).jsonArray.map { it.jsonPrimitive.content }.toSet()
        assertEquals(names("run_frames"), SandboxRunFrame.serializer().descriptor.getElementDescriptor(1).elementNames.toSet())
        assertEquals(names("view_outcomes"), ViewOutcome.serializer().descriptor.getElementDescriptor(1).elementNames.toSet())
    }
}
