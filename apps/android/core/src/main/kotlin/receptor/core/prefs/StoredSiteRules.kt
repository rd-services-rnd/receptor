package receptor.core.prefs

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import receptor.core.ReceptorJson
import receptor.core.net.SitePattern
import receptor.core.net.SitePatternResult

object StoredSiteRules {
    private val listSerializer = ListSerializer(String.serializer())

    fun toStored(patterns: List<SitePattern>): String =
        ReceptorJson.encodeToString(listSerializer, patterns.map { it.canonical }.distinct())

    fun parse(stored: String?, recordInputFailure: (String) -> Unit): List<SitePattern> {
        if (stored.isNullOrBlank()) return emptyList()
        val raw = runCatching { ReceptorJson.decodeFromString(listSerializer, stored) }.getOrNull()
        if (raw == null) {
            recordInputFailure("Invalid stored site list")
            return emptyList()
        }
        val out = LinkedHashMap<String, SitePattern>()
        var hadInvalid = false
        for (entry in raw) {
            when (val parsed = SitePattern.parse(entry)) {
                is SitePatternResult.Valid -> out.putIfAbsent(parsed.pattern.canonical, parsed.pattern)
                is SitePatternResult.Invalid -> hadInvalid = true
            }
        }
        if (hadInvalid) recordInputFailure("Invalid site pattern in stored list")
        return out.values.toList()
    }
}
