package app.receptor.broker.activity

import app.receptor.broker.R
import receptor.core.policy.PausedBy

internal fun toPausePlaceText(pausedBy: PausedBy, getText: (Int, List<Any>) -> String): String = when (pausedBy) {
    PausedBy.OwnerHere -> getText(R.string.common_pause_place_here, emptyList())
    is PausedBy.OwnerFrom -> getText(R.string.common_pause_place_from, listOf(pausedBy.place))
}
