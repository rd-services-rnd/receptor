package receptor.core.audit

data class LogAlteration(val firstBadSeq: Long?) {
    companion object {
        const val STORED_PREFIX = "broken"

        fun find(storedCheck: String): LogAlteration? =
            if (storedCheck.startsWith(STORED_PREFIX)) LogAlteration(storedCheck.removePrefix(STORED_PREFIX).trim().toLongOrNull()) else null
    }
}
