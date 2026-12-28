package app.receptor.broker.activity

import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import app.receptor.broker.R
import android.text.format.Formatter
import app.receptor.broker.activity.ActivityFeed.Kind
import app.receptor.broker.activity.ActivityFeed.Line
import app.receptor.broker.ui.getCountedString
import receptor.core.audit.AuditEntry
import receptor.core.audit.NetBlockedDetail
import receptor.core.audit.NetReachedDetail
import receptor.core.net.EgressBlockReason

internal object NetActivityLines {
    fun reached(app: BrokerApp, e: AuditEntry, who: String): Line? {
        val detail = NetReachedDetail.parse(e.detail, BrokerLog::recordFailure) ?: return null
        val sentence = if (detail.hosts.isNotEmpty()) {
            app.resources.getCountedString(R.string.feed_net_reached_one, R.string.feed_net_reached_other, detail.hosts.size, detail.hosts.size)
        } else {
            app.resources.getCountedString(R.string.feed_net_connections_one, R.string.feed_net_connections_other, detail.more, detail.more)
        }
        val lines = buildList {
            detail.hosts.forEach { h ->
                add(app.getString(
                    R.string.feed_net_host_bytes,
                    h.host,
                    Formatter.formatShortFileSize(app, h.up),
                    Formatter.formatShortFileSize(app, h.down),
                ))
            }
            if (detail.hosts.isNotEmpty() && detail.more > 0) {
                add(app.resources.getCountedString(R.string.feed_net_more_one, R.string.feed_net_more_other, detail.more, detail.more))
            }
        }
        return Line(
            kind = Kind.LEFT,
            at = e.ts,
            actor = e.actor,
            who = who,
            sentence = sentence,
            second = lines.joinToString("\n").ifEmpty { null },
            command = detail.cmd,
            seq = e.seq,
            worthALook = false,
        )
    }

    fun blocked(app: BrokerApp, e: AuditEntry, who: String): Line? {
        val detail = NetBlockedDetail.parse(e.detail, BrokerLog::recordFailure) ?: return null
        val reason = detail.parsedReason
        val reasonText = app.getString(toReasonText(reason))
        val tries = app.resources.getCountedString(R.string.feed_net_tries_one, R.string.feed_net_tries_other, detail.tries, detail.tries)
        val second = app.getString(R.string.feed_net_blocked_detail, reasonText, tries)
        return Line(
            kind = Kind.REFUSED,
            at = e.ts,
            actor = e.actor,
            who = who,
            sentence = app.getString(R.string.feed_net_blocked, detail.host),
            second = second,
            command = detail.cmd,
            seq = e.seq,
            worthALook = true,
            blockedSite = detail.suggestedPattern,
            blockedSiteReason = reason,
        )
    }

    private fun toReasonText(reason: EgressBlockReason?): Int = when (reason) {
        EgressBlockReason.ON_BLOCKED_LIST -> R.string.feed_net_reason_blocked_list
        EgressBlockReason.DECLINED -> R.string.feed_you_said_no
        EgressBlockReason.NO_ANSWER -> R.string.feed_no_answer
        EgressBlockReason.PAUSED -> R.string.feed_receptor_was_paused
        EgressBlockReason.SNI_MISMATCH, EgressBlockReason.HOST_MISMATCH -> R.string.feed_net_reason_name_mismatch
        EgressBlockReason.DISALLOWED_ADDRESS -> R.string.feed_net_reason_address
        EgressBlockReason.INTERNET_OFF -> R.string.feed_net_reason_internet_off
        EgressBlockReason.NOT_ALLOWED, EgressBlockReason.INVALID_TARGET, null -> R.string.feed_net_reason_not_allowed
    }
}
