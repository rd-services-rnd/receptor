package receptor.core.auth

sealed interface ClientIdInput {
    class Registered(val id: String) : ClientIdInput
    class MetadataUrl(val url: String) : ClientIdInput
    data object Missing : ClientIdInput

    companion object {
        fun parse(value: String?): ClientIdInput = when {
            value == null -> Missing
            value.startsWith("https://") -> MetadataUrl(value)
            else -> Registered(value)
        }
    }
}
