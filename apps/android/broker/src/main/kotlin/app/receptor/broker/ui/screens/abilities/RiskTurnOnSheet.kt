package app.receptor.broker.ui.screens.abilities

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.receptor.broker.R
import app.receptor.broker.risk.Risks
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Group
import app.receptor.uikit.page.ListRow
import app.receptor.uikit.page.Para
import app.receptor.uikit.page.Trailing
import app.receptor.uikit.sheet.ConfirmSheet
import app.receptor.uikit.sheet.SheetAction
import app.receptor.uikit.sheet.SheetLead
import app.receptor.uikit.theme.Dimens
import receptor.core.policy.ModeText
import receptor.core.policy.RiskyShare

@Composable
internal fun RiskTurnOnSheet(
    risk: Risks.Switch,
    sharers: List<RiskSharer>,
    choices: Map<String, Boolean>,
    onChoose: (connectionId: String, isChosen: Boolean) -> Unit,
    needsPin: Boolean,
    isEnabled: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    ConfirmSheet(
        title = stringResource(R.string.abilities_risk_turn_on_ask, risk.title),
        action = SheetAction(stringResource(R.string.common_turn_on), SheetAction.Kind.FINGERPRINT, dismissOnClick = false, isEnabled = isEnabled, onClick = onConfirm),
        onDismiss = onDismiss,
        hasOwnScroll = sharers.isNotEmpty(),
    ) {
        SheetLead(stringResource(R.string.abilities_risk_turn_on_line, stringResource(risk.line), risk.level.word))
        if (needsPin) Para(stringResource(R.string.modules_pin_setup), top = Dimens.itemGap)
        if (sharers.isEmpty()) return@ConfirmSheet
        Gap(Dimens.inset)
        Group(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            sharers.forEach { (agent, use) ->
                val (connection, record) = agent
                item {
                    when (use) {
                        RiskyShare.Use.GIVEN_BY_MODE -> ListRow(connection.name, subtitle = ModeText.toTitle(record.view), value = stringResource(R.string.common_on))
                        RiskyShare.Use.CHOSEN_BY_OWNER -> ListRow(
                            connection.name,
                            subtitle = ModeText.toTitle(record.view),
                            trailing = Trailing.Switch(choices.getValue(connection.id)) { onChoose(connection.id, it) },
                        )
                    }
                }
            }
        }
    }
}
