package receptor.core.shared

import receptor.core.cli.UsageException
import java.util.Locale

object PhotoSubjects {
    const val DEFAULT_MIN_CONFIDENCE = 0.7f
    const val MAX_SUGGESTIONS = 5
    private val separators = Regex("[^\\p{L}\\p{N}]+")

    fun normalizeWords(text: String): List<String> =
        text.split(separators).filter(String::isNotEmpty).map { it.lowercase(Locale.ROOT) }

    fun matchesLabel(label: String, queryWords: List<String>): Boolean {
        if (queryWords.isEmpty()) return false
        return normalizeWords(label).containsAll(queryWords)
    }

    private fun parseWords(query: String) = normalizeWords(query).ifEmpty { throw UsageException("--subject needs a word") }

    fun requireKnown(query: String, knownSubjects: List<String>): List<String> {
        val words = parseWords(query)
        if (knownSubjects.any { matchesLabel(it, words) }) return words
        val suggestions = suggestClosest(query, knownSubjects)
        val closest = if (suggestions.isEmpty()) "" else " Closest: ${suggestions.joinToString(", ")}."
        throw UsageException("Unknown subject '${query.trim()}'.$closest Run 'receptor photos subjects' to see all.")
    }

    private data class Suggestion(val label: String, val rank: Int, val wordDistance: Int, val labelDistance: Int)

    fun suggestClosest(query: String, knownSubjects: List<String>, maxCount: Int = MAX_SUGGESTIONS): List<String> {
        val wanted = normalizeWords(query).joinToString(" ")
        if (wanted.isEmpty() || maxCount <= 0) return emptyList()
        return knownSubjects.distinct().map { label ->
            val words = normalizeWords(label)
            val whole = words.joinToString(" ")
            val rank = when {
                whole.startsWith(wanted) || words.any { it.startsWith(wanted) } -> 0
                wanted in whole -> 1
                else -> 2
            }
            val distance = editDistance(wanted, whole)
            Suggestion(label, rank, minOf(distance, words.minOfOrNull { editDistance(wanted, it) } ?: distance), distance)
        }.sortedWith(compareBy({ it.rank }, { it.wordDistance }, { it.labelDistance }, { it.label.lowercase(Locale.ROOT) }, { it.label }))
            .take(maxCount).map { it.label }
    }

    private fun editDistance(query: String, label: String): Int {
        val row = IntArray(label.length + 1) { it }
        for ((i, letter) in query.withIndex()) {
            var diagonal = row[0]
            row[0] = i + 1
            for (j in label.indices) {
                val above = row[j + 1]
                row[j + 1] = if (letter == label[j]) diagonal else 1 + minOf(diagonal, above, row[j])
                diagonal = above
            }
        }
        return row.last()
    }

    fun listMatchingLabels(
        labels: List<PhotoLabel>,
        queryWords: List<String>,
        minConfidence: Float = DEFAULT_MIN_CONFIDENCE,
    ): List<String> = labels.filter { it.confidence >= minConfidence && matchesLabel(it.text, queryWords) }
        .sortedWith(compareByDescending<PhotoLabel> { it.confidence }.thenBy { it.text })
        .map { it.text }.distinct()
}
