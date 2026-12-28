package receptor.core.files

@JvmInline
value class FrontHome private constructor(val connectionId: String) {
    val directory get() = "$ROOT/$connectionId"
    val home get() = "$directory/$HOME"
    val tmp get() = "$directory/$TMP"

    companion object {
        const val ROOT = "agents"
        private const val HOME = "home"
        private const val TMP = "tmp"
        private val format = Regex("[a-zA-Z0-9_-]{1,64}")

        fun find(connectionId: String?): FrontHome? = connectionId?.takeIf(format::matches)?.let(::FrontHome)

        fun parse(connectionId: String): FrontHome = requireNotNull(find(connectionId)) { "Invalid front home connection ID" }
    }
}
