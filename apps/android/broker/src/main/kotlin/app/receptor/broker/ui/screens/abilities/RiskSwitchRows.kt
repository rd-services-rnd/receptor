package app.receptor.broker.ui.screens.abilities

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.risk.Risks
import app.receptor.broker.ui.rememberPermissionAsker
import app.receptor.uikit.page.Group
import app.receptor.uikit.page.ListRow
import app.receptor.uikit.page.Trailing
import receptor.core.modules.DeclaredSwitch
import receptor.core.modules.ModuleDeclarationLimits
import receptor.core.modules.ModuleQuote
import receptor.core.modules.pin.LockScreenPin
import receptor.core.policy.PhoneSwitchChange

@Composable
internal fun RiskSwitchRows(
    app: BrokerApp,
    offered: List<Risks.Switch>,
    declared: List<DeclaredSwitch>,
) {
    val asker = rememberPermissionAsker(app)
    val tick by app.changes.collectAsState()
    val states = remember(tick, offered) { offered.associateWith { Risks.isSwitchedOn(app, it) } }
    val pinEntry = rememberLockScreenPinEntry(app)
    val turnOn = rememberRiskTurnOn(app, asker, tick, pinEntry)
    val lockScreenPin = if (states[Risks.Switch.UNLOCK_PIN] == true) rememberLockScreenPin(app, tick, pinEntry) else null
    Group {
        offered.forEach { s ->
            val on = states[s] == true
            val label = declared.singleOrNull { it.ability == s.ability }?.label
            item {
                val title = label?.let { ModuleQuote.singleLine(it.title, ModuleDeclarationLimits.MAX_TITLE_CODE_POINTS) } ?: s.title
                val line = label?.let { ModuleQuote.singleLine(it.description, ModuleDeclarationLimits.MAX_DESCRIPTION_CODE_POINTS) } ?: stringResource(s.line)
                ListRow(title, subtitle = stringResource(R.string.abilities_risk_subtitle, s.level.word, line), trailing = Trailing.Switch(on) { want ->
                    if (!want) asker.askPhoneSwitch(PhoneSwitchChange.SetRisky(s.ability, false)) else turnOn(s.ability, null)
                })
            }
            if (s == Risks.Switch.UNLOCK_PIN && lockScreenPin != null && lockScreenPin != LockScreenPin.NO_PROVIDER) {
                item { LockScreenPinRow(lockScreenPin, pinEntry.couldNotOpen, pinEntry::open, pinEntry::checkAgain) }
            }
        }
    }
}
