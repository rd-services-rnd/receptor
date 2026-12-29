package receptor.core.shared

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import receptor.core.approval.OwnerRequest

@Serializable
sealed interface FileRequestAnswer {
    @Serializable @SerialName("shared")
    data class Shared(val itemId: String) : FileRequestAnswer

    @Serializable @SerialName("declined")
    data object Declined : FileRequestAnswer
}

@Serializable
data class FileRequest(
    override val id: String,
    override val connectionId: String,
    val words: RequestWords,
    override val expiresAtMs: Long,
    val answer: FileRequestAnswer? = null,
    override val answeredAtMs: Long? = null,
) : OwnerRequest {
    override val isAnswered: Boolean get() = answer != null
    override val isDeclined: Boolean get() = answer == FileRequestAnswer.Declined

    companion object {
        const val OPEN_MS = OwnerRequest.OPEN_MS
        const val QUIET_AFTER_DECLINE_MS = OwnerRequest.QUIET_AFTER_DECLINE_MS

        fun build(id: String, connectionId: String, words: RequestWords, askedAtMs: Long) = FileRequest(id, connectionId, words, askedAtMs + OPEN_MS)
    }
}
