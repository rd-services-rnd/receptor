package app.receptor.broker.ui.screens.settings

import app.receptor.uikit.control.FilledButton
import app.receptor.uikit.control.TextLine
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Group
import app.receptor.uikit.page.ListRow
import app.receptor.uikit.page.Para
import app.receptor.uikit.page.SectionLabel
import app.receptor.uikit.page.Trailing
import app.receptor.uikit.sheet.Sheet
import app.receptor.uikit.sheet.SheetTitle
import app.receptor.uikit.theme.Dimens
import app.receptor.broker.ui.screens.setup.ReadinessRows
import app.receptor.broker.ui.screens.setup.SetupReadiness
import app.receptor.broker.ui.screens.setup.listIncompleteReadiness
import app.receptor.uikit.sheet.rememberResumeCount
import app.receptor.broker.ui.*
import receptor.core.prefs.OwnerName
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.receptor.broker.BrokerApp
import app.receptor.broker.phone.BuildInfo
import app.receptor.broker.R
import app.receptor.broker.pin.Unlock
import app.receptor.broker.ui.screens.module.ModuleSettings

@Composable
fun SettingsScreen(app: BrokerApp, nav: Nav, tick: Long) {
    val context = LocalContext.current
    val owner = remember(tick) { app.prefs.ownerName }
    val version = remember { BuildInfo.findInstalled(context, context.packageName)?.version ?: "?" }
    val resumed = rememberResumeCount()
    val incomplete = remember(tick, resumed) { listIncompleteReadiness(app) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var wakeAsk by remember(tick) { mutableStateOf(Unlock.shouldWakeAndAsk(app)) }

    Page(stringResource(R.string.settings_title), nav) {
        SectionLabel(stringResource(R.string.settings_section_you))
        Group {
            item {
                ListRow(stringResource(R.string.settings_what_agents_call_you), subtitle = owner, trailing = Trailing.Edit, onClick = { editing = true })
            }
        }
        SectionLabel(stringResource(R.string.common_this_phone))
        Group {
            item {
                ListRow(stringResource(R.string.settings_wake_and_ask), subtitle = stringResource(R.string.settings_wake_explained),
                    trailing = Trailing.Switch(wakeAsk) { on -> Unlock.setWakeAndAsk(app, on); wakeAsk = on })
            }
            item { ListRow(stringResource(R.string.settings_version), subtitle = version, onClick = { nav.push(Route.Updates) }) }
        }
        Gap(Dimens.stackGap)
        ReadinessRows(app, listOf(SetupReadiness.LOCK_SCREEN, SetupReadiness.TILE), incomplete)
        ModuleSettings(app, nav, tick)
        SectionLabel(stringResource(R.string.settings_section_help))
        Group {
            item { ListRow(stringResource(R.string.settings_diagnostics), onClick = { nav.push(Route.Diagnostics) }) }
            item { ListRow(stringResource(R.string.settings_about), onClick = { nav.push(Route.About) }) }
        }
    }

    if (editing) {
        var name by rememberSaveable { mutableStateOf(if (owner == OwnerName.DEFAULT) "" else owner) }
        val save: () -> Unit = {
            app.prefs.ownerName = name
            app.changed()
            editing = false
        }
        Sheet({ editing = false }) {
            SheetTitle(stringResource(R.string.settings_what_agents_call_you), Modifier.padding(start = Dimens.unit))
            Para(stringResource(R.string.settings_name_explained), quiet = true, top = 4.dp)
            Gap(12.dp)
            TextLine(name, { name = it }, stringResource(R.string.settings_your_name), onDone = save)
            Gap(16.dp)
            FilledButton(stringResource(R.string.settings_save), save, Modifier.fillMaxWidth())
        }
    }
}
