package receptor.core.shared

import receptor.core.cli.AgentLabel

object ShownName {
    private const val FALLBACK = "Shared"
    private val hiddenCategories = setOf(CharCategory.PRIVATE_USE, CharCategory.UNASSIGNED)
    private val whitespace = Regex("\\s+")

    fun clean(text: String): String =
        text.map { if (AgentLabel.isUnsafe(it) || it.category in hiddenCategories) ' ' else it }.joinToString("").replace(whitespace, " ").trim()

    fun build(picked: String, taken: List<String>): String {
        val shown = clean(picked.replace('/', ' '))
        val base = if (shown.isEmpty() || shown == "." || shown == "..") FALLBACK else shown
        val used = taken.map(String::lowercase).toSet()
        if (base.lowercase() !in used) return base
        val dot = base.lastIndexOf('.').takeIf { it > 0 } ?: base.length
        return generateSequence(2) { it + 1 }.map { "${base.take(dot)} $it${base.drop(dot)}" }.first { it.lowercase() !in used }
    }
}
