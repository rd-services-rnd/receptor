package receptor.core.prefs

import kotlinx.serialization.Serializable
import receptor.core.ReceptorJson
import receptor.core.notifications.WideAccess

@Serializable
data class StoredWideAccess(val checkInAtMs: Long, val sinceMs: Long? = null) {
    companion object {
        fun toStored(access: WideAccess): String =
            ReceptorJson.encodeToString(serializer(), StoredWideAccess(access.checkInAtMs, access.sinceMs))

        fun parse(stored: String?, recordInputFailure: (String) -> Unit): WideAccess? {
            if (stored == null) return null
            val parsed = runCatching { ReceptorJson.decodeFromString(serializer(), stored) }.getOrNull()
            if (parsed == null) recordInputFailure("Invalid stored wide access")
            return parsed?.let { WideAccess(it.sinceMs, it.checkInAtMs) }
        }
    }
}
