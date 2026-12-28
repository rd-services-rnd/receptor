package app.receptor.broker.approval

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.receptor.broker.ApprovalActivity
import app.receptor.broker.R
import app.receptor.uikit.theme.Glyphs
import app.receptor.uikit.theme.ReceptorTheme
import java.text.DateFormat
import java.util.Date

@Composable
internal fun ApprovalActivity.Gone(ended: Approvals.Ended?) {
    val isApproved = ended?.outcome == Approvals.Ended.Outcome.APPROVED
    val outcome = stringResource(if (isApproved) R.string.approval_ended_approved else R.string.approval_ended_nothing_done)
    ResultPage(
        icon = if (isApproved) Glyphs.tick else Glyphs.history,
        tint = if (isApproved) ReceptorTheme.colors.ok else ReceptorTheme.colors.text2,
        heading = stringResource(R.string.approval_ended),
        line = ended.takeUnless { lockedScreenHidesRequestDetail() }?.let { toEndedLine(it, outcome) } ?: outcome,
        onClose = { finish() },
    )
}

@Composable
private fun toEndedLine(ended: Approvals.Ended, outcome: String): String {
    val asked = if (ended.title.endsWith("?")) stringResource(R.string.approval_ended_asked_question, ended.title.removeSuffix("?"))
        else stringResource(R.string.approval_ended_asked_to, ended.act.replaceFirstChar { it.lowercase() })
    return stringResource(R.string.approval_ended_detail, ended.who, asked, DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(ended.at)), outcome)
}
