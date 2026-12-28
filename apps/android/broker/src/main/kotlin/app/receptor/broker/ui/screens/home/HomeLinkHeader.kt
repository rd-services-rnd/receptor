package app.receptor.broker.ui.screens.home

import app.receptor.broker.R
import app.receptor.broker.problems.ProblemWords
import app.receptor.uikit.page.BannerTone
import receptor.core.connection.HomeLinkStatus

internal data class HomeLinkHeader(val title: String, val line: String, val tone: BannerTone, val canLinkAgain: Boolean = false)

internal fun buildHomeLinkHeader(
    status: HomeLinkStatus,
    ownServerHost: String?,
    text: (id: Int, arg: String?) -> String,
): HomeLinkHeader? = when (status) {
    HomeLinkStatus.Normal, is HomeLinkStatus.Waiting -> null
    HomeLinkStatus.Connecting -> HomeLinkHeader(
        title = text(R.string.home_link_connecting, null),
        line = text(R.string.home_link_connecting_line, null),
        tone = BannerTone.Ask,
    )
    HomeLinkStatus.NotLinked -> ProblemWords.buildNotLinked { id, _ -> text(id, null) }.let { words ->
        HomeLinkHeader(words.title, words.text.orEmpty(), tone = BannerTone.Danger, canLinkAgain = true)
    }
    is HomeLinkStatus.Down -> {
        val reason = status.reason?.trim()?.trimEnd('.')?.takeIf { it.isNotEmpty() }
        HomeLinkHeader(
            title = text(R.string.home_link_unreachable, null),
            line = when {
                ownServerHost != null -> text(R.string.relay_unreachable, ownServerHost)
                reason != null -> text(R.string.home_link_down_reason, reason)
                else -> text(R.string.home_link_down, null)
            },
            tone = BannerTone.Danger,
        )
    }
}
