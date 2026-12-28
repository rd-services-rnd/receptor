package receptor.core.prefs

sealed interface StoredTraffic {
    data object Missing : StoredTraffic
    data object Invalid : StoredTraffic
    data class At(val atMs: Long) : StoredTraffic

    fun toEpochMillis(): Long = when (this) {
        Missing, Invalid -> 0L
        is At -> atMs
    }

    companion object {
        fun parse(stored: String?, recordInputFailure: (String) -> Unit): StoredTraffic {
            if (stored == null) return Missing
            return stored.toLongOrNull()?.let(::At) ?: run {
                recordInputFailure("Invalid stored traffic time")
                Invalid
            }
        }
    }
}
