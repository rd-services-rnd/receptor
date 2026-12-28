package receptor.core.events

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

class EventFilter(private val conditions: List<Condition>) {
    data class Condition(val key: String, val op: String, val value: String)

    fun matches(type: String, data: JsonObject): Boolean = conditions.all { c ->
        val actual = if (c.key == "type") type else (data[c.key] as? JsonPrimitive)?.contentOrNull
        when (c.op) {
            "=" -> actual == c.value
            "!=" -> actual != c.value
            else -> actual?.contains(c.value, ignoreCase = true) == true
        }
    }

    override fun toString() = conditions.joinToString(" ") { "${it.key}${it.op}${it.value}" }

    companion object {
        val ALL = EventFilter(emptyList())

        fun parse(specs: List<String>): EventFilter = EventFilter(specs.map { spec ->
            val m = Regex("^([A-Za-z_][\\w.]*)(!=|=|~)(.*)$").find(spec)
                ?: throw IllegalArgumentException("'$spec' isn't key=value, key!=value or key~text")
            Condition(m.groupValues[1], m.groupValues[2], m.groupValues[3])
        })

        fun typeMatches(pattern: String, type: String): Boolean {
            val p = pattern.removeSuffix("*")
            return type == pattern || (pattern.endsWith("*") && type.startsWith(p)) || type.startsWith("$pattern.")
        }
    }
}
