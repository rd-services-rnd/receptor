package app.receptor.broker.ui.screens.agent

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import app.receptor.broker.BrokerApp
import app.receptor.broker.agents.OwnerPermissions
import app.receptor.broker.R
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.page.Gap
import app.receptor.broker.ui.LearnMore
import app.receptor.broker.ui.ModeSections
import app.receptor.broker.ui.Nav
import app.receptor.broker.ui.Page
import app.receptor.uikit.page.Para
import app.receptor.uikit.page.RadioRow
import app.receptor.broker.ui.Route
import app.receptor.broker.ui.rememberPermissionAsker
import receptor.core.policy.AgentChange
import receptor.core.policy.ModeText
import receptor.core.policy.ModeView

@Composable
fun ModeScreen(app: BrokerApp, nav: Nav, connectionId: String, tick: Long) {
    val asker = rememberPermissionAsker(app)
    val connection = remember(tick) { app.auth.connections().firstOrNull { it.id == connectionId } }
    val record = remember(tick) { OwnerPermissions.findAgent(app, connectionId) }
    if (connection == null || record == null) {
        Page(stringResource(R.string.mode_title_agent, stringResource(R.string.approval_the_agent)), nav) {
            Para(stringResource(R.string.connection_gone), top = Dimens.labelGap)
        }
        return
    }
    val view = record.view
    ReadSandboxUsage(app, connectionId, tick)
    Page(stringResource(R.string.mode_title_agent, connection.name), nav) {
        AgentSandboxStatus(
            app,
            connectionId,
            connection.name,
            record,
            tick,
        )
        val isKey = connection.kind is receptor.core.auth.ConnectionKind.Key
        if (isKey) Para(stringResource(R.string.key_limit))
        if (AgentChange.listModesNeedingFingerprint(record).any { connection.kind.permits(it.settings) }) {
            Para(stringResource(R.string.mode_more_needs_fingerprint, connection.name), quiet = true, top = Dimens.labelGap)
        }
        Gap(Dimens.labelGap)
        ModeSections(
            accepts = { connection.kind.permits(it.settings) },
            hasCustom = !isKey,
            isSelected = { view == ModeView.Named(it) },
            onChoose = { asker.askAgent(connectionId, connection.name, AgentChange.UseMode(it)) },
        ) {
            item {
                RadioRow(
                    ModeText.toTitle(ModeView.Custom(null)),
                    view is ModeView.Custom,
                    onSelect = { nav.replace(Route.Custom(connectionId)) },
                    subtitle = ModeText.CUSTOM_SUBTITLE,
                )
            }
        }
        LearnMore(stringResource(R.string.mode_always))
    }
}
