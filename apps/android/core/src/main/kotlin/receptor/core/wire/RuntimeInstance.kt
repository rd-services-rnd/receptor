package receptor.core.wire

import receptor.core.Ids

@JvmInline
value class RuntimeInstance private constructor(val id: String) {
    companion object {
        private val FORMAT = Regex("[a-z0-9]{1,32}")
        private const val LENGTH = 12

        fun create(ids: Ids) = RuntimeInstance(ids.short(LENGTH))

        fun parse(raw: String?): RuntimeInstance =
            RuntimeInstance(requireNotNull(raw?.takeIf(FORMAT::matches)) { "bad runtime instance" })
    }
}
