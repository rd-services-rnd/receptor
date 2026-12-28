package app.receptor.broker.ui.screens.files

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
import app.receptor.broker.ui.Nav
import app.receptor.broker.ui.Page
import app.receptor.broker.ui.rememberFingerprint
import app.receptor.uikit.control.DestructiveButton
import app.receptor.uikit.page.EmptyState
import app.receptor.uikit.page.Group
import app.receptor.uikit.page.ListRow
import app.receptor.uikit.page.Para
import app.receptor.uikit.page.SectionLabel
import app.receptor.uikit.page.Trailing
import app.receptor.uikit.sheet.rememberResumeCount
import app.receptor.uikit.theme.Dimens
import receptor.core.abilities.AbilityId
import receptor.core.policy.ModeText
import receptor.core.shared.SharedItem

@Composable
internal fun SharedItemPage(app: BrokerApp, nav: Nav, itemId: String, tick: Long) {
    val resumed = rememberResumeCount()
    val item = remember(tick, resumed, itemId) { app.sharedFiles.owner.get().findItem(itemId) }
    if (item == null) {
        Page(stringResource(R.string.abilities_files_title), nav) { EmptyState(stringResource(R.string.files_removed)) }
        return
    }
    val agents = remember(tick, resumed) { OwnerPermissions.listAgents(app) }
    Page(
        item.name, nav,
        buttons = {
            DestructiveButton(stringResource(R.string.files_stop_sharing), {
                app.sharedFiles.owner.removeItem(item)
                nav.pop()
            }, Modifier.fillMaxWidth())
        },
    ) {
        if (agents.isEmpty()) {
            Para(stringResource(R.string.files_not_shared))
        } else {
            SectionLabel(stringResource(R.string.abilities_agents), top = Dimens.labelGap)
            Group { agents.forEach { agent -> item { ItemAgentRow(app, item, agent, tick, resumed) } } }
        }
        if (item.isFolder) Para(stringResource(R.string.files_agents_read), quiet = true, top = Dimens.labelGap)
    }
}

@Composable
private fun ItemAgentRow(app: BrokerApp, item: SharedItem, agent: OwnerPermissions.Agent, tick: Long, resumed: Int) {
    val context = LocalContext.current
    val fp = rememberFingerprint()
    val connection = agent.connection
    val canUseFiles = remember(connection.id, tick, resumed) { Abilities.toChoice(app.prefs, connection.id, AbilityId.FILES).isOn }
    ListRow(
        connection.name,
        subtitle = if (canUseFiles) ModeText.toTitle(agent.record.view) else stringResource(R.string.files_off_for, connection.name),
        trailing = Trailing.Switch(item.isSharedWith(connection.id)) { isShared ->
            if (!isShared) app.sharedFiles.owner.setAccess(item, connection, isShared = false)
            else fp.ask(context.getString(R.string.files_share_item_ask, item.name, connection.name)) {
                app.sharedFiles.owner.setAccess(item, connection, isShared = true)
            }
        },
    )
}
