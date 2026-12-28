package app.receptor.module.pin

import app.receptor.uikit.apps.AppChoice
import app.receptor.uikit.apps.toPickerLines
import app.receptor.uikit.apps.filterByName
import app.receptor.uikit.apps.PickerLine
import app.receptor.uikit.R as KitR
import app.receptor.uikit.page.WorkingRow
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.receptor.uikit.control.TextLine
import app.receptor.uikit.page.AppIcon
import app.receptor.uikit.page.EmptyState
import app.receptor.uikit.page.GroupItem
import app.receptor.uikit.page.ListRow
import app.receptor.uikit.page.PageTitle
import app.receptor.uikit.page.collapsesTitle
import app.receptor.uikit.page.rememberTitleCollapse
import app.receptor.uikit.page.pageColumn
import app.receptor.uikit.page.PageListArea
import app.receptor.uikit.page.scrolled
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.ReceptorTheme
import app.receptor.uikit.touch.CoveredTouchNotice
import app.receptor.uikit.touch.CoveredTouches

@Composable
internal fun ChooseAppPage(apps: List<AppChoice>?, touches: CoveredTouches, onUp: () -> Unit, onPick: (AppChoice) -> Unit) {
    var search by rememberSaveable { mutableStateOf("") }
    val scroll = rememberLazyListState()
    val collapse = rememberTitleCollapse()
    Column(Modifier.fillMaxSize().background(ReceptorTheme.colors.bg).imePadding().collapsesTitle(collapse)) {
        PageTitle(stringResource(R.string.choose_app), onUp, collapse, scrolled = scroll.scrolled)
        Column(Modifier.pageColumn().padding(start = Dimens.margin, end = Dimens.margin, bottom = Dimens.itemGap)) {
            CoveredTouchNotice(touches)
            TextLine(search, { search = it }, stringResource(KitR.string.apps_search))
        }
        PageListArea(Modifier.weight(1f)) { padding ->
            LazyColumn(Modifier.fillMaxSize(), scroll, padding) {
                if (apps == null) item { WorkingRow(stringResource(KitR.string.apps_finding)) } else foundApps(filterByName(toPickerLines(apps), search), onPick)
            }
        }
    }
}

private fun LazyListScope.foundApps(found: List<PickerLine>, onPick: (AppChoice) -> Unit) {
    if (found.isEmpty()) item { EmptyState(stringResource(KitR.string.apps_none_match)) }
    itemsIndexed(found, key = { _, line -> line.choice.packageName }) { index, line ->
        val app = line.choice
        GroupItem(index, found.size) {
            ListRow(
                app.label,
                leading = { AppIcon(app.packageName, PinLog::recordFailure) },
                onClick = { onPick(app) },
                subtitle = if (line.hasSharedLabel) app.packageName else null,
            )
        }
    }
}
