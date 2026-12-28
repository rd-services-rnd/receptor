package receptor.core.remote

@JvmInline
value class ConnectionRef private constructor(val value: String) {
    companion object {
        private val SHAPE = Regex("^[a-z0-9]{1,32}$")

        fun find(raw: String?): ConnectionRef? = raw?.takeIf(SHAPE::matches)?.let(::ConnectionRef)

        fun parse(raw: String?): ConnectionRef = requireNotNull(find(raw)) { "Unreadable connection ref" }
    }
}
