package app.receptor.broker.ui.screens.home

import app.receptor.broker.R
import app.receptor.broker.activity.toPausePlaceText
import receptor.core.policy.PausedBy

internal fun buildPausedLine(
    pausedBy: PausedBy,
    pausedAtMs: Long,
    toTimeText: (Long) -> String,
    getText: (Int, List<Any>) -> String,
): String {
    val place = toPausePlaceText(pausedBy, getText)
    return if (pausedAtMs > 0L) getText(R.string.home_paused_at, listOf(toTimeText(pausedAtMs), place))
    else getText(R.string.home_paused_no_time, listOf(place))
}
