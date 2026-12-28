package app.receptor.broker.ui.screens.agent

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.receptor.broker.apps.AppGate
import app.receptor.broker.BrokerApp
import app.receptor.broker.agents.OwnerPermissions
import app.receptor.broker.R
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Group
import app.receptor.broker.ui.LearnMore
import app.receptor.uikit.page.ListRow
import app.receptor.broker.ui.Nav
import app.receptor.uikit.control.OutlinedButton
import app.receptor.broker.ui.Page
import app.receptor.uikit.page.Para
import app.receptor.broker.ui.Route
import app.receptor.uikit.page.SectionLabel
import app.receptor.uikit.page.Trailing
import app.receptor.broker.ui.rememberPermissionAsker
import receptor.core.cli.Outbound
import receptor.core.features.Feature
import receptor.core.policy.AgentChange
import receptor.core.policy.EffectiveSwitches
import receptor.core.policy.ModeView

@StringRes
internal fun toAskingTitle(kind: Outbound): Int = when (kind) {
    Outbound.TEXTS -> R.string.custom_ask_texts
    Outbound.CALLS -> R.string.custom_ask_calls
    Outbound.ANSWERS -> R.string.custom_ask_answers
    Outbound.SHARES -> R.string.custom_ask_shares
    Outbound.WEBHOOKS -> R.string.custom_ask_webhooks
    Outbound.CHANGES -> R.string.custom_ask_changes
}

@Composable
fun CustomScreen(app: BrokerApp, nav: Nav, connectionId: String, tick: Long) {
    val asker = rememberPermissionAsker(app)
    val connection = remember(tick) { app.auth.connections().firstOrNull { it.id == connectionId } }
    val record = remember(tick) { OwnerPermissions.findAgent(app, connectionId) }
    if (connection == null || record == null) {
        Page(stringResource(R.string.custom_title, stringResource(R.string.approval_the_agent)), nav) {
            Para(stringResource(R.string.connection_gone), top = Dimens.labelGap)
        }
        return
    }
    val name = connection.name
    val settings = record.settings
    val switches = EffectiveSwitches.build(settings)
    fun ask(change: AgentChange) = asker.askAgent(connectionId, name, change)
    Page(stringResource(R.string.custom_title, name), nav) {
        SectionLabel(stringResource(R.string.custom_can_do, name))
        Group {
            item { ListRow(stringResource(R.string.custom_act), trailing = Trailing.Switch(settings.canAct) { ask(AgentChange.SetActs(it)) }) }
            if (AppGate.isOffered(app)) item {
                ListRow(
                    stringResource(R.string.custom_any_app),
                    enabled = switches.anyApp,
                    trailing = Trailing.Switch(settings.canUseAnyApp) { ask(AgentChange.SetAnyApp(it)) },
                )
            }
            if (app.features.has(Feature.CODE)) item {
                ListRow(
                    stringResource(R.string.custom_run_code),
                    subtitle = if (switches.code) null else stringResource(R.string.custom_run_code_asks),
                    enabled = switches.code,
                    trailing = Trailing.Switch(settings.code.runsCode) { ask(AgentChange.SetCode(it)) },
                )
            }
        }
        SandboxSection(app, nav, asker, connectionId, name, record, tick)
        AgentSandboxStatus(app, connectionId, name, record, tick)

        SectionLabel(stringResource(R.string.custom_ask_before, name))
        Group {
            item {
                ListRow(
                    stringResource(R.string.custom_ask_everything),
                    subtitle = if (settings.code.runsCode) stringResource(R.string.custom_ask_everything_stops_code) else null,
                    trailing = Trailing.Switch(settings.asksEveryStep) { ask(AgentChange.SetAsksEveryStep(it)) },
                )
            }
            Outbound.entries.filter { app.features.has(it.feature) }.forEach { kind ->
                item {
                    ListRow(
                        stringResource(toAskingTitle(kind)),
                        enabled = switches.asking,
                        trailing = Trailing.Switch(settings.asks(kind)) { ask(AgentChange.SetAsking(kind, it)) },
                    )
                }
            }
            item {
                ListRow(
                    stringResource(R.string.custom_after_reading),
                    enabled = switches.asking,
                    trailing = Trailing.Switch(settings.asksAfterReading) { ask(AgentChange.SetAsksAfterReading(it)) },
                )
            }
        }
        LearnMore(stringResource(R.string.custom_after_reading_more))

        CustomRiskyAbilities(app, OwnerPermissions.Agent(connection, record), asker, tick, ::ask)

        when (val view = record.view) {
            is ModeView.Custom -> {
                val sameAs = view.sameAs
                Gap(Dimens.section)
                if (sameAs != null) OutlinedButton(stringResource(R.string.custom_use_mode, sameAs.label), { ask(AgentChange.UseMode(sameAs)) }, Modifier.fillMaxWidth())
                else OutlinedButton(stringResource(R.string.custom_choose_mode), { nav.replace(Route.Mode(connectionId)) }, Modifier.fillMaxWidth())
            }
            is ModeView.Named -> Unit
        }
    }
}
