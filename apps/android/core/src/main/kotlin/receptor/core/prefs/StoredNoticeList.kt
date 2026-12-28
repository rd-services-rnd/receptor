package receptor.core.prefs

import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import receptor.core.ReceptorJson

object StoredNoticeList {
    fun <T> parse(stored: String?, noticeSerializer: KSerializer<T>, recordInputFailure: (String) -> Unit): List<T> {
        if (stored == null) return emptyList()
        return runCatching { ReceptorJson.decodeFromString(ListSerializer(noticeSerializer), stored) }.getOrElse {
            recordInputFailure("Invalid stored notices")
            emptyList()
        }
    }
}
