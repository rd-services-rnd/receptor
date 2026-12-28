package receptor.core.prefs

sealed interface StoredTracking {
    data object Off : StoredTracking
    data object Invalid : StoredTracking
    data class Every(val intervalMs: Long) : StoredTracking

    companion object {
        internal const val MIN_INTERVAL_MS = 60_000L

        fun parse(stored: String?, recordInputFailure: (String) -> Unit): StoredTracking {
            if (stored.isNullOrEmpty()) return Off
            return stored.toLongOrNull()?.takeIf { it >= MIN_INTERVAL_MS }?.let(::Every) ?: run {
                recordInputFailure("Invalid stored tracking interval")
                Invalid
            }
        }
    }
}
