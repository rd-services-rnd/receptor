package receptor.core.expected

class CaseTable(vararg names: String) {
    private val columns = names.map(::Column)
    private val casesByOutcome = LinkedHashMap<String, MutableList<List<Set<Int>>>>()

    fun add(outcome: Any?, vararg values: Any?) {
        require(values.size == columns.size) { "Give one value for each of ${columns.map { it.name }}" }
        casesByOutcome.getOrPut(outcome.toString()) { mutableListOf() } += columns.zip(values) { column, value -> setOf(column.getOrAddIndex(toText(value))) }
    }

    fun render(): String = buildString {
        columns.forEach { append(it.toHeading()) }
        casesByOutcome.forEach { (outcome, cases) ->
            append("\n=> ${outcome.replace("\n", "\n   ")}\n")
            mergeCases(cases).forEach { append("   ${toLine(it)}\n") }
        }
    }

    private fun toLine(case: List<Set<Int>>): String = columns.zip(case)
        .mapNotNull { (column, indices) -> column.describeUnlessEvery(indices) }
        .joinToString("; ")
        .ifEmpty { EVERY_CASE }

    private fun toText(value: Any?): String = when (value) {
        is String -> "\"${value.replace("\\", "\\\\").replace("\n", "\\n").replace("\t", "\\t")}\""
        is Collection<*> -> value.joinToString(", ", "[", "]", transform = ::toText)
        else -> value.toString()
    }

    private class Column(val name: String) {
        private val values = mutableListOf<String>()

        fun getOrAddIndex(value: String): Int = values.indexOf(value).takeIf { it >= 0 } ?: values.size.also { values += value }

        fun toHeading(): String {
            val (long, short) = values.partition(::isLong)
            val shortLine = if (short.isEmpty()) "" else " ${short.joinToString(SEPARATOR)}"
            return "$name:$shortLine\n" + long.joinToString("") { "   #${values.indexOf(it)} $it\n" }
        }

        fun describeUnlessEvery(indices: Set<Int>): String? =
            if (indices.size == values.size) null else "$name ${indices.sorted().joinToString(SEPARATOR) { if (isLong(values[it])) "#$it" else values[it] }}"

        private fun isLong(value: String) = value.length > MAX_INLINE_LENGTH
    }

    companion object {
        private const val SEPARATOR = " | "
        private const val EVERY_CASE = "every case"
        private const val MAX_INLINE_LENGTH = 32

        internal fun mergeCases(cases: List<List<Set<Int>>>): List<List<Set<Int>>> {
            val merged = cases.first().indices.reversed().fold(cases, ::mergeColumn)
            return if (merged.size == cases.size) cases else mergeCases(merged)
        }

        private fun mergeColumn(cases: List<List<Set<Int>>>, column: Int): List<List<Set<Int>>> = cases
            .groupBy { case -> case.filterIndexed { index, _ -> index != column } }
            .values
            .map { alike -> alike.first().mapIndexed { index, values -> if (index == column) alike.flatMap { it[column] }.toSet() else values } }
    }
}
