package receptor.core.approval

import java.time.Instant
import java.time.temporal.ChronoUnit

interface OwnerRequest {
    val id: String
    val connectionId: String
    val expiresAtMs: Long
    val answeredAtMs: Long?
    val isAnswered: Boolean
    val isDeclined: Boolean

    val expiresText: String get() = Instant.ofEpochMilli(expiresAtMs).truncatedTo(ChronoUnit.SECONDS).toString()

    fun isOpen(nowMs: Long): Boolean = !isAnswered && nowMs < expiresAtMs

    fun isQuieting(nowMs: Long): Boolean = isDeclined && isAnsweredWithinQuiet(nowMs)

    fun isAnsweredWithinQuiet(nowMs: Long): Boolean = answeredAtMs?.let { nowMs < it + QUIET_AFTER_DECLINE_MS } == true

    companion object {
        const val OPEN_MS = 24 * 3_600_000L
        const val QUIET_AFTER_DECLINE_MS = 3_600_000L
    }
}

fun <T : OwnerRequest> List<T>.listOpen(nowMs: Long): List<T> = filter { it.isOpen(nowMs) }

fun <T : OwnerRequest> List<T>.withRequest(request: T, nowMs: Long): List<T> =
    filter { nowMs < it.expiresAtMs || it.isQuieting(nowMs) } + request
