package app.receptor.broker.approval

import androidx.annotation.StringRes
import app.receptor.broker.R

internal data class RequestResult(@StringRes val text: Int, val who: String? = null, val isAddition: Boolean = false) {
    val isAnswer: Boolean get() = text != R.string.approval_ran_out

    fun toText(isDetailHidden: Boolean, getText: (Int, List<Any>) -> String): String = when {
        isAnswer -> getText(text, emptyList())
        isDetailHidden || who == null -> getText(R.string.approval_ran_out_unnamed, emptyList())
        isAddition -> getText(R.string.approval_ran_out_addition, emptyList())
        else -> getText(text, listOf(who))
    }

    fun toHeading(isDetailHidden: Boolean, getText: (Int, List<Any>) -> String): String =
        when {
            isDetailHidden || who == null -> getText(R.string.approval_ran_out_heading_unnamed, emptyList())
            isAddition -> getText(R.string.approval_ran_out_addition, emptyList())
            else -> getText(R.string.approval_ran_out_heading, listOf(who))
        }

    companion object {
        fun buildRanOut(who: String?, isAddition: Boolean = false) = RequestResult(R.string.approval_ran_out, who, isAddition)
    }
}

internal fun findNextRequest(pending: List<Approvals.Request>, currentId: String?, nowMs: Long): Approvals.Request? =
    pending.firstOrNull { it.id != currentId && nowMs < it.endsAt }

internal fun hasRanOut(request: Approvals.Request?, ended: Approvals.Ended?, wasOnScreen: Boolean, nowMs: Long): Boolean = when {
    request != null -> nowMs >= request.endsAt
    else -> wasOnScreen && ended?.outcome == Approvals.Ended.Outcome.RAN_OUT
}
