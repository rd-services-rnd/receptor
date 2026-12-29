package app.receptor.broker.ui.screens.connect

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.abilities.Abilities
import app.receptor.broker.agents.OwnerPermissions
import app.receptor.broker.ui.*
import app.receptor.broker.ui.screens.SetupPage
import app.receptor.broker.ui.screens.agent.AgentSandboxStatus
import app.receptor.broker.ui.screens.toSharedAbilityNames
import app.receptor.uikit.control.FilledButton
import app.receptor.uikit.control.QuietButton
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Group
import app.receptor.uikit.page.ListRow
import app.receptor.uikit.page.Para
import app.receptor.uikit.page.QuoteBlock
import app.receptor.uikit.page.SectionLabel
import app.receptor.uikit.theme.Dimens
import receptor.core.abilities.AbilityId
import receptor.core.auth.Connection
import receptor.core.connect.ConnectClient
import receptor.core.policy.ModeText

internal fun finishConnect(nav: Nav, newConnectionId: String, hasConnection: (String) -> Boolean) {
    nav.leaveConnect()
    val showing = nav.current as? Route.Connection
    if (showing != null && !hasConnection(showing.connectionId)) {
        nav.replace(Route.Connection(newConnectionId))
    }
}

@Composable
internal fun Connected(app: BrokerApp, nav: Nav, conn: Connection, client: ConnectClient, tick: Long) {
    val record = remember(conn.id, tick) { OwnerPermissions.findAgent(app, conn.id) }
    val shared = remember(conn.id, tick) { Abilities.listChosenForAgent(app, conn.id) }
    val canReadNotifications = remember(conn.id, tick) {
        Abilities.listUsable(Abilities.getGrantFacts(app), shared).any { it.id == AbilityId.NOTIFICATIONS }
    }
    val question = remember(tick) { app.prefs.firstQuestion.takeIf { app.auth.connections().size == 1 } }
    val finish = {
        app.prefs.firstQuestion = null
        finishConnect(nav, conn.id) { id -> app.auth.connections().any { it.id == id } }
    }
    val outcome = stringResource(R.string.connect_is_connected, conn.name)
    SetupPage(
        if (question == null) outcome else stringResource(R.string.setup_ask_title),
        buttons = {
            if (question == null) FilledButton(stringResource(R.string.connect_done), finish, Modifier.fillMaxWidth())
            else {
                AskButton(client, question.prompt)
                QuietButton(stringResource(R.string.connect_done), finish)
            }
        },
    ) {
        if (question == null) Gap(Dimens.inset)
        else {
            Gap(Dimens.labelGap)
            QuoteBlock(question.prompt)
            SectionLabel(outcome)
        }
        Group {
            record?.let { item { ListRow(stringResource(R.string.connections_mode), value = ModeText.toTitle(it.view)) } }
            item {
                val subtitle = toSharedAbilityNames(app.features, shared)
                val count = stringResource(R.string.setup_abilities_on, shared.size)
                ListRow(stringResource(R.string.common_abilities), subtitle = subtitle.ifEmpty { null }, value = count)
            }
        }
        record?.let { AgentSandboxStatus(app, conn.id, conn.name, it, tick) }
        if (question != null) return@SetupPage
        SectionLabel(toTryItLine(stringResource(R.string.connect_try_it), conn, client))
        QuoteBlock(stringResource(if (canReadNotifications) R.string.setup_connected_example else R.string.connect_sample_prompt))
    }
}

@Composable
private fun AskButton(client: ConnectClient, prompt: String) {
    val context = LocalContext.current
    val copyLabel = stringResource(R.string.setup_ask_copy)
    val link = client.askLink
    link?.note?.let { Para(it) }
    if (link != null) Para(stringResource(R.string.setup_ask_copied), quiet = true)
    FilledButton(link?.label ?: copyLabel, {
        copy(context, copyLabel, prompt)
        link?.let { openUrl(context, it.toUrl(prompt)) }
    }, Modifier.fillMaxWidth())
}
