package receptor.core.prefs

import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import receptor.core.ReceptorJson

object StoredAppRules {
    fun <T> parse(stored: String?, ruleSerializer: KSerializer<T>, recordInputFailure: (String) -> Unit): Map<String, T> {
        if (stored == null) return emptyMap()
        return runCatching {
            ReceptorJson.decodeFromString(MapSerializer(String.serializer(), ruleSerializer), stored)
        }.getOrElse {
            recordInputFailure("Invalid stored app rules")
            emptyMap()
        }
    }
}
