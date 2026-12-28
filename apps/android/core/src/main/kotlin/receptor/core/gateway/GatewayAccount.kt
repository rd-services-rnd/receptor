package receptor.core.gateway

@JvmInline
value class GatewayAccount private constructor(val value: String) {
    companion object {
        const val MIN_LENGTH = 3
        const val MAX_LENGTH = 254
        private const val AT = '@'
        private const val FIRST_CHARACTER = '!'
        private const val LAST_CHARACTER = '~'

        fun parse(text: String?): GatewayAccount? {
            val trimmed = text?.trim() ?: return null
            if (trimmed.length !in MIN_LENGTH..MAX_LENGTH) return null
            if (trimmed.any { it !in FIRST_CHARACTER..LAST_CHARACTER }) return null
            if (!hasOneAtBetweenOtherCharacters(trimmed)) return null
            return GatewayAccount(trimmed)
        }

        private fun hasOneAtBetweenOtherCharacters(text: String): Boolean {
            val at = text.indexOf(AT)
            return at > 0 && at < text.lastIndex && text.indexOf(AT, at + 1) < 0
        }
    }
}
