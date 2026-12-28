package receptor.core.remote

object RelayStatement {
    private const val LABEL = "receptor-relay-v1"
    private const val LINE_SEPARATOR = "\n"

    fun build(purpose: String, vararg fields: String): ByteArray =
        (listOf(LABEL, purpose) + fields)
            .joinToString(LINE_SEPARATOR)
            .toByteArray(Charsets.UTF_8)
}
