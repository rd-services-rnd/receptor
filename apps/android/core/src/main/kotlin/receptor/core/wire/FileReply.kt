package receptor.core.wire

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.findText
import receptor.core.findWholeNumber
import receptor.core.sandbox.SandboxSlot
import receptor.core.files.FrontHome

sealed interface FileReply<out T> {
    data object Unavailable : FileReply<Nothing>
    class Available<T>(val file: T) : FileReply<T>
    data class Sandbox(val slot: SandboxSlot, val assignment: String)
    class Share(val path: String, val sandbox: Sandbox?, val frontHome: FrontHome?)
    class Upload(val dir: String, val sandbox: Sandbox?, val maxBytes: Result<Long>, val frontHome: FrontHome?)

    companion object {
        private const val PATH = "path"
        private const val DIR = "dir"
        private const val MAX_BYTES = "maxBytes"
        const val FRONT_CONNECTION = "front_connection"

        fun buildShare(path: String, sandbox: Sandbox?, frontHome: FrontHome? = null): JsonObject = buildJsonObject {
            put(PATH, path)
            frontHome?.let { put(FRONT_CONNECTION, it.connectionId) }
            sandbox?.let {
                put(SandboxAccess.SLOT, it.slot.key)
                put(SandboxAccess.ASSIGNMENT, it.assignment)
            }
        }

        fun buildUpload(dir: String, maxBytes: Long, sandbox: Sandbox?, frontHome: FrontHome? = null): JsonObject = buildJsonObject {
            put(DIR, dir)
            put(MAX_BYTES, maxBytes)
            frontHome?.let { put(FRONT_CONNECTION, it.connectionId) }
            sandbox?.let {
                put(SandboxAccess.SLOT, it.slot.key)
                put(SandboxAccess.ASSIGNMENT, it.assignment)
            }
        }

        fun parseShare(raw: JsonElement): FileReply<Share> {
            val reply = raw as? JsonObject ?: return Unavailable
            val path = requireNotNull(reply.findText(PATH)) { "a share reply without a path" }
            return Available(Share(path, parseSandbox(reply), parseFrontHome(reply)))
        }

        fun parseUpload(raw: JsonElement, recordInputFailure: (String) -> Unit): FileReply<Upload> {
            val reply = raw as? JsonObject ?: return Unavailable
            val dir = requireNotNull(reply.findText(DIR)) { "an upload reply without a folder" }
            val maxBytes = runCatching { requireNotNull(reply.findWholeNumber(MAX_BYTES)) { "an upload reply without a size limit" } }
                .onFailure { recordInputFailure("Invalid upload size") }
            return Available(Upload(dir, parseSandbox(reply), maxBytes, parseFrontHome(reply)))
        }

        private fun parseFrontHome(reply: JsonObject): FrontHome? {
            if (FRONT_CONNECTION !in reply) return null
            require(SandboxAccess.SLOT !in reply && SandboxAccess.ASSIGNMENT !in reply) { "a reply routed to both a front home and a sandbox" }
            return FrontHome.parse(requireNotNull(reply.findText(FRONT_CONNECTION)) { "a front home without a connection" })
        }

        private fun parseSandbox(reply: JsonObject): Sandbox? {
            if (SandboxAccess.SLOT !in reply && SandboxAccess.ASSIGNMENT !in reply) return null
            val slot = requireNotNull(reply.findText(SandboxAccess.SLOT)?.let(SandboxSlot::findByKey)) { "a sandbox reply without a known slot" }
            val assignment = requireNotNull(reply.findText(SandboxAccess.ASSIGNMENT)?.takeIf { it.isNotBlank() }) { "a sandbox reply without an assignment" }
            return Sandbox(slot, assignment)
        }
    }
}
