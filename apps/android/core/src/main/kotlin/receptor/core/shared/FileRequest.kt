package receptor.core.shared

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
sealed interface FileRequestAnswer {
    @Serializable @SerialName("shared")
    data class Shared(val itemId: String) : FileRequestAnswer

    @Serializable @SerialName("declined")
    data object Declined : FileRequestAnswer
}

@Serializable
data class FileRequest(
    val id: String,
    val connectionId: String,
    val words: RequestWords,
    val expiresAtMs: Long,
    val answer: FileRequestAnswer? = null,
    val answeredAtMs: Long? = null,
) {
    fun isOpen(nowMs: Long): Boolean = answer == null && nowMs < expiresAtMs

    fun isQuieting(nowMs: Long): Boolean =
        answer == FileRequestAnswer.Declined && answeredAtMs != null && nowMs < answeredAtMs + QUIET_AFTER_DECLINE_MS

    companion object {
        const val OPEN_MS = 24 * 3_600_000L
        const val QUIET_AFTER_DECLINE_MS = 3_600_000L

        fun build(id: String, connectionId: String, words: RequestWords, askedAtMs: Long) = FileRequest(id, connectionId, words, askedAtMs + OPEN_MS)
    }
}
