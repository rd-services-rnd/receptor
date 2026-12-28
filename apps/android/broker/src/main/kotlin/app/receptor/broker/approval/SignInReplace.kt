package app.receptor.broker.approval

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.receptor.broker.agents.OwnerPermissions
import app.receptor.broker.R
import app.receptor.uikit.page.RadioGroup
import app.receptor.uikit.page.RadioRow
import app.receptor.broker.ui.date
import receptor.core.auth.SignInTargets
import receptor.core.auth.SignInTarget
import receptor.core.policy.ModeText

@Composable
internal fun SignInReplace(replaceable: List<OwnerPermissions.Agent>, draft: SignInDraft, onChange: (SignInDraft) -> Unit) {
    val showsDates = replaceable.size > 1
    RadioGroup {
        replaceable.forEach { agent ->
            val target = SignInTarget.Replace(agent.connection.id)
            item {
                RadioRow(
                    agent.connection.name,
                    draft.target == target,
                    onSelect = { onChange(draft.copy(target = target)) },
                    subtitle = toReplaceLine(agent, showsDates),
                )
            }
        }
        item {
            RadioRow(
                stringResource(R.string.approval_replace_add_agent),
                draft.target == SignInTarget.NewAgent,
                onSelect = { onChange(draft.copy(target = SignInTarget.NewAgent)) },
            )
        }
    }
}

@Composable
private fun toReplaceLine(agent: OwnerPermissions.Agent, showsDates: Boolean): String {
    val mode = ModeText.toTitle(agent.record.view)
    if (!showsDates) return stringResource(R.string.connections_signed_out_mode, mode)
    return stringResource(R.string.approval_replace_line_dated, mode, date(SignInTargets.toLastSignInMs(agent.connection)))
}
