package receptor.core.net

object SiteListEntry {
    fun has(list: List<SitePattern>, pattern: SitePattern): Boolean = list.any { it.canonical == pattern.canonical }

    fun isAlreadyAllowed(allowed: List<SitePattern>, blocked: List<SitePattern>, pattern: SitePattern): Boolean =
        has(allowed, pattern) && !has(blocked, pattern)

    fun isAlreadyBlocked(allowed: List<SitePattern>, blocked: List<SitePattern>, pattern: SitePattern): Boolean =
        has(blocked, pattern) && !has(allowed, pattern)
}
