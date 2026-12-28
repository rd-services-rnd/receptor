package receptor.core.shared

sealed interface AgentPath {
    val parts: List<String>

    data class Shared(override val parts: List<String>) : AgentPath
    data class Own(override val parts: List<String>) : AgentPath {
        fun buildText(): String = parts.joinToString("/", prefix = if (parts.firstOrNull() == SharedItem.ROOT) HOME_PREFIX else "")
    }

    companion object {
        private const val HOME_PREFIX = "~/"

        fun findShared(raw: String): Shared? {
            if (raw.startsWith("/")) return null
            val parts = splitOrNull(raw) ?: return null
            return if (parts.firstOrNull() == SharedItem.ROOT) Shared(parts.drop(1)) else null
        }

        fun isShared(raw: String): Boolean = findShared(raw) != null

        fun parse(raw: String, home: String?): AgentPath {
            val inHome = when {
                raw == "~" -> ""
                raw.startsWith(HOME_PREFIX) -> raw.removePrefix(HOME_PREFIX)
                home != null && raw == home -> ""
                home != null && raw.startsWith("$home/") -> raw.removePrefix("$home/")
                raw.startsWith("/") -> throw FileReachText.buildOutOfReach(raw)
                else -> null
            }
            val parts = splitOrNull(inHome ?: raw) ?: throw FileReachText.buildOutOfReach(raw)
            return (if (inHome == null) findShared(raw) else null) ?: Own(parts)
        }

        private fun splitOrNull(path: String): List<String>? =
            path.split('/').filter { it.isNotEmpty() && it != "." }.takeUnless { '\u0000' in path || ".." in it }
    }
}
