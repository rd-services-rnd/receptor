package receptor.core.policy

sealed interface MessagingAct {
    val app: String
    val chat: String?
    val typedText: String?

    data class Tap(
        override val app: String,
        override val chat: String?,
        override val typedText: String?,
        val element: String?,
    ) : MessagingAct

    data class Type(
        override val app: String,
        override val chat: String?,
        override val typedText: String?,
    ) : MessagingAct
}
