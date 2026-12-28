package receptor.core.remote

@JvmInline
value class RelayPhoneId private constructor(val value: String) {
    companion object {
        const val FORMAT = "[0-9a-f]{12}"
        private val SHAPE = Regex("^$FORMAT$")

        fun parse(raw: String?): RelayPhoneId = RelayPhoneId(requireNotNull(raw?.takeIf(SHAPE::matches)) { "Unreadable relay phone id" })
    }
}
