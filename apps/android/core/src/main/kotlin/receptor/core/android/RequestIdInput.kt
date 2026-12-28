package receptor.core.android

sealed interface RequestIdInput {
    data object Missing : RequestIdInput
    class Id(val value: String) : RequestIdInput

    fun findId(pending: () -> String?): String? = when (this) {
        Missing -> pending()
        is Id -> value
    }

    companion object {
        fun parse(value: String?): RequestIdInput = value?.let(::Id) ?: Missing
    }
}
