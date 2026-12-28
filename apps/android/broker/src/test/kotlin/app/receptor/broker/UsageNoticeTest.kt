package app.receptor.broker

import app.receptor.broker.notify.UsageNotice
import app.receptor.broker.notify.UsagePause
import app.receptor.broker.notify.buildUsageNotice
import app.receptor.broker.notify.findUsagePause
import app.receptor.broker.notify.toAuditDetail
import receptor.core.gateway.GatewayUsageLimit
import receptor.core.gateway.GatewayUsageLimit.Limit
import java.text.DateFormat
import java.util.Date
import kotlin.test.Test
import kotlin.test.assertEquals

class UsageNoticeTest {
    private fun notice(detail: String) = buildUsageNotice(detail, 1_000, {
        assertEquals(61_000L, it)
        "10:00"
    }) { id, args -> StringsXml.getText(id).format(*args.toTypedArray()) }

    @Test fun theDailyResetShowsTheLocalTime() {
        val detail = GatewayUsageLimit(Limit.REQUESTS_PER_DAY, 1, 1, 60).toAuditDetail()
        assertEquals(UsageNotice("Receptor address paused until 10:00", "Daily limit reached."), notice(detail))
    }

    @Test fun theMonthlyResetIncludesTheLocalDate() {
        val detail = GatewayUsageLimit(Limit.BYTES_PER_MONTH, 1, 1, 60).toAuditDetail()
        val date = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(61_000))
        assertEquals(UsageNotice("Receptor address paused until 10:00 on $date", "Monthly data limit reached."), notice(detail))
    }

    @Test fun aLimitPausesTheAddressOnlyUntilItResets() {
        val detail = GatewayUsageLimit(Limit.REQUESTS_PER_DAY, 1, 1, 60).toAuditDetail()
        fun find(detail: String, nowMs: Long) = findUsagePause(detail, 1_000, nowMs, { "10:00" }) { id, args -> StringsXml.getText(id).format(*args.toTypedArray()) }
        assertEquals(UsagePause("requests-per-day", UsageNotice("Receptor address paused until 10:00", "Daily limit reached.")), find(detail, 60_999))
        assertEquals(null, find(detail, 61_000))
        assertEquals(null, find(Limit.REQUESTS_PER_DAY.wireName, 1_000))
    }

    @Test fun entriesWithoutAResetTimeDoNotGuessOne() {
        assertEquals(UsageNotice("Daily limit reached."), notice(Limit.REQUESTS_PER_DAY.wireName))
        assertEquals(UsageNotice("Usage limit reached."), notice("unknown"))
    }
}
