package receptor.core.policy

import receptor.core.Clock

private const val DEFAULT_CODE_LIFETIME_MS = 30 * 60_000L

class RecentCodes(private val clock: Clock, private val keepMs: Long = DEFAULT_CODE_LIFETIME_MS) {
    private val codes = LinkedHashMap<String, Long>()

    fun see(text: String?) = see(listOf(text))

    fun see(shownTogether: Iterable<String?>) = remember(Redact.findCodes(shownTogether))

    fun seeScreen(textsInOrder: List<String>) = remember(Redact.findCodesBesideLabels(textsInOrder))

    @Synchronized
    private fun remember(found: List<String>) = found.forEach { codes[normalise(it)] = clock.now() }

    @Synchronized
    fun leaks(text: String): Boolean {
        val now = clock.now()
        codes.entries.removeAll { now - it.value > keepMs }
        if (codes.isEmpty()) return false
        val digits = text.filter(Char::isDigit)
        val compact = normalise(text)
        return codes.keys.any { code ->
            if (code.all(Char::isDigit)) code in digits else code in compact
        }
    }

    private fun normalise(text: String) = text.filter(Char::isLetterOrDigit).uppercase()
}
