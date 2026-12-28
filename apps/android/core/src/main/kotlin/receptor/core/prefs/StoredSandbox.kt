package receptor.core.prefs

import kotlinx.serialization.Serializable
import receptor.core.ReceptorJson
import receptor.core.sandbox.SandboxAssignment
import receptor.core.sandbox.SandboxSlot

@Serializable
data class StoredSandbox(val slot: String, val uid: Int, val id: String) {
    companion object {
        fun toStored(assignment: SandboxAssignment): String =
            ReceptorJson.encodeToString(serializer(), StoredSandbox(assignment.slot.key, assignment.uid, assignment.id))

        fun parse(stored: String?, recordInputFailure: (String) -> Unit): SandboxAssignment? {
            if (stored == null) return null
            val parsed = runCatching { ReceptorJson.decodeFromString(serializer(), stored) }.getOrNull()
            val assignment = parsed?.let { p -> SandboxSlot.findByKey(p.slot)?.takeIf { p.uid > 0 && p.id.isNotBlank() }?.let { SandboxAssignment(it, p.uid, p.id) } }
            if (assignment == null) recordInputFailure("Invalid stored sandbox assignment")
            return assignment
        }
    }
}
