package app.receptor.broker.notify

import app.receptor.broker.R
import receptor.core.gateway.GatewayUsageLimit
import receptor.core.gateway.GatewayUsageLimit.Limit
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.TimeUnit

private const val SEPARATOR = ":"
private val longestMonthSeconds = TimeUnit.DAYS.toSeconds(31)

internal fun GatewayUsageLimit.toAuditDetail() = limit.wireName + SEPARATOR + resetsInSeconds

internal data class UsageNotice(val title: String, val body: String? = null)

internal data class UsagePause(val limit: String, val notice: UsageNotice)

private fun findResetMs(detail: String, recordedAtMs: Long): Long? =
    detail.substringAfter(SEPARATOR, "").toLongOrNull()?.takeIf { it in 0..longestMonthSeconds }
        ?.let { recordedAtMs + TimeUnit.SECONDS.toMillis(it) }

internal fun findUsagePause(
    detail: String,
    recordedAtMs: Long,
    nowMs: Long,
    clock: (Long) -> String,
    getText: (Int, List<Any>) -> String,
): UsagePause? {
    val resetMs = findResetMs(detail, recordedAtMs) ?: return null
    if (nowMs >= resetMs) return null
    return UsagePause(detail.substringBefore(SEPARATOR), buildUsageNotice(detail, recordedAtMs, clock, getText))
}

internal fun buildUsageNotice(
    detail: String,
    recordedAtMs: Long,
    clock: (Long) -> String,
    getText: (Int, List<Any>) -> String,
): UsageNotice {
    val limit = Limit.find(detail.substringBefore(SEPARATOR))
    val body = getText(when (limit) {
        Limit.REQUESTS_PER_DAY -> R.string.feed_usage_limit_requests
        Limit.BYTES_PER_MONTH -> R.string.feed_usage_limit_data
        null -> return UsageNotice(getText(R.string.feed_usage_limit, emptyList()))
    }, emptyList())
    val resetMs = findResetMs(detail, recordedAtMs) ?: return UsageNotice(body)
    val time = clock(resetMs)
    val until = if (limit == Limit.BYTES_PER_MONTH) {
        val date = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(resetMs))
        getText(R.string.common_time_on_date, listOf(time, date))
    } else time
    return UsageNotice(getText(R.string.feed_usage_limit_until, listOf(until)), body)
}
