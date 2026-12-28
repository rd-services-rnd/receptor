package receptor.core.prefs

import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import receptor.core.ReceptorJson

object StoredHiddenApps {
    fun parsePackages(stored: String?): Set<String> {
        if (stored.isNullOrBlank()) return emptySet()
        return ReceptorJson.parseToJsonElement(stored).jsonArray.map { it.jsonPrimitive.content }.toSet()
    }
}
