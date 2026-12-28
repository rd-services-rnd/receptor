package app.receptor.broker.approval

import app.receptor.broker.R

internal class MissedRequest(val who: String, val askedAt: String, val act: String) {
    fun toText(getText: (Int, List<Any>) -> String): String =
        getText(R.string.common_missed_request, listOf(who, act.replaceFirstChar { it.lowercase() }, askedAt))
}
