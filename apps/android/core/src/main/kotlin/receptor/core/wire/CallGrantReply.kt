package receptor.core.wire

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.cli.CommandFailure
import receptor.core.findText
import receptor.core.cli.Reason
import receptor.core.mcp.ToolRefusalText
import receptor.core.sandbox.SandboxSlot

sealed interface CallGrantReply {
    fun toWire(): JsonObject

    data class Granted(val grant: String, val target: CallTarget) : CallGrantReply {
        override fun toWire(): JsonObject = buildJsonObject {
            put(GRANT, grant)
            put(ExecMode.KEY, target.execMode.key)
            (target as? CallTarget.Sandbox)?.let { put(SLOT, it.slot.key) }
        }
    }

    data class Refused(val reason: Reason, val text: String) : CallGrantReply {
        override fun toWire(): JsonObject = buildJsonObject {
            put(REFUSED, reason.key)
            put(TEXT, text)
        }
    }

    companion object {
        const val GRANT = "grant"
        const val SLOT = SandboxAccess.SLOT
        const val REFUSED = "refused"
        const val TEXT = "text"

        fun buildRefused(failure: CommandFailure): Refused =
            Refused(requireNotNull(failure.refusal) { "a refused call grant needs a reason" }, ToolRefusalText.build(failure))

        fun parse(reply: JsonElement): CallGrantReply? {
            val fields = reply as? JsonObject ?: return null
            fun text(key: String) = fields.findText(key)
            text(REFUSED)?.let { key ->
                val reason = Reason.find(key) ?: return null
                return Refused(reason, text(TEXT) ?: return null)
            }
            val grant = text(GRANT) ?: return null
            val target = when (ExecMode.find(text(ExecMode.KEY)) ?: return null) {
                ExecMode.RECEPTOR -> CallTarget.Receptor
                ExecMode.SHELL -> CallTarget.Sandbox(SandboxSlot.findByKey(text(SLOT) ?: return null) ?: return null)
            }
            return Granted(grant, target)
        }
    }
}
