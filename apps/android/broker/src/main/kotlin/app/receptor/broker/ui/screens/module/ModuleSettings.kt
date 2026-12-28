package app.receptor.broker.ui.screens.module

import app.receptor.broker.modules.findModuleSection
import app.receptor.broker.modules.ModuleRow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.ui.AppIcon
import app.receptor.broker.ui.Nav
import app.receptor.broker.ui.Route
import app.receptor.uikit.page.Group
import app.receptor.uikit.page.ListRow
import app.receptor.uikit.page.SectionLabel
import app.receptor.uikit.sheet.rememberResumeCount
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.ReceptorTheme

@Composable
internal fun ModuleSettings(app: BrokerApp, nav: Nav, tick: Long) {
    val rows = remember(tick) { findModuleSection(app.modules.listInstalled()) } ?: return
    val unfinished = rememberUnfinishedModule(app, rows, tick, rememberResumeCount())
    SectionLabel(stringResource(R.string.modules_title))
    ModuleRows(rows, unfinished) { nav.push(Route.Module(it)) }
}

@Composable
internal fun ModuleRows(rows: List<ModuleRow>, unfinished: Set<String>, onOpen: (String) -> Unit) = Group {
    rows.forEach { row ->
        item {
            val status = row.toStatusLabelRes()
            val shown = if (status == R.string.common_on && row.packageName in unfinished) R.string.modules_finish_setup else status
            val needsOwner = shown != R.string.common_on && shown != R.string.common_off
            ListRow(
                title = row.label,
                leading = { AppIcon(row.packageName, Dimens.icon) },
                value = if (needsOwner) null else stringResource(shown),
                subtitle = if (needsOwner) stringResource(shown) else null,
                subtitleTint = ReceptorTheme.colors.ask,
                onClick = { onOpen(row.packageName) },
            )
        }
    }
}
