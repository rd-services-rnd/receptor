package app.receptor.module.screen.avoid

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import app.receptor.module.screen.R
import app.receptor.module.screen.ScreenLog
import app.receptor.uikit.R as KitR
import app.receptor.uikit.apps.PickerLine
import app.receptor.uikit.apps.filterByName
import app.receptor.uikit.control.FilledButton
import app.receptor.uikit.control.TextLine
import app.receptor.uikit.page.AppIcon
import app.receptor.uikit.page.Banner
import app.receptor.uikit.page.CheckRow
import app.receptor.uikit.page.EmptyState
import app.receptor.uikit.page.Group
import app.receptor.uikit.page.GroupItem
import app.receptor.uikit.page.ListRow
import app.receptor.uikit.page.PageListArea
import app.receptor.uikit.page.PageTitle
import app.receptor.uikit.page.Para
import app.receptor.uikit.page.SectionLabel
import app.receptor.uikit.page.WorkingRow
import app.receptor.uikit.page.collapsesTitle
import app.receptor.uikit.page.hasRoomForPinnedButtons
import app.receptor.uikit.page.pageColumn
import app.receptor.uikit.page.rememberTitleCollapse
import app.receptor.uikit.page.scrolled
import app.receptor.uikit.page.toWrappingName
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.Glyphs
import app.receptor.uikit.theme.ReceptorTheme
import app.receptor.uikit.touch.CoveredTouchNotice
import app.receptor.uikit.touch.CoveredTouches

internal class AvoidListView(
    val apps: AvoidableApps,
    val choice: AvoidChoice,
    val isBusy: Boolean,
    val hasFailed: Boolean,
    val arePauseNoticesOff: Boolean,
)

internal class AvoidListActions(
    val onUp: () -> Unit,
    val onChoose: (Set<String>) -> Unit,
    val onSave: () -> Unit,
    val onOpenNotices: () -> Unit,
)

@Composable
internal fun AvoidListPage(view: AvoidListView?, touches: CoveredTouches, actions: AvoidListActions) {
    var search by rememberSaveable { mutableStateOf("") }
    val scroll = rememberLazyListState()
    val collapse = rememberTitleCollapse()
    val isPinned = hasRoomForPinnedButtons()
    Column(Modifier.fillMaxSize().background(ReceptorTheme.colors.bg).imePadding().collapsesTitle(collapse)) {
        PageTitle(stringResource(R.string.apps_to_avoid), actions.onUp, collapse, scrolled = scroll.scrolled)
        PageListArea(Modifier.weight(1f)) { padding ->
            LazyColumn(Modifier.fillMaxSize(), scroll, padding) {
                item(key = "lead") { Lead(view, touches) }
                if (view == null) {
                    item(key = "finding") { WorkingRow(stringResource(KitR.string.apps_finding), Modifier.padding(top = Dimens.section)) }
                } else {
                    item(key = "search") {
                        TextLine(search, { search = it }, stringResource(KitR.string.apps_search), Modifier.padding(top = Dimens.itemGap))
                    }
                    appLists(view, search, actions.onChoose)
                    item(key = "notes") { Notes(view, actions.onOpenNotices) }
                    if (!isPinned) item(key = "save") { SaveButton(view, actions.onSave, Modifier.padding(top = Dimens.section)) }
                }
            }
        }
        if (isPinned && view != null) {
            Column(Modifier.pageColumn().navigationBarsPadding().padding(horizontal = Dimens.margin, vertical = Dimens.itemGap)) {
                SaveButton(view, actions.onSave)
            }
        }
    }
}

@Composable
private fun Lead(view: AvoidListView?, touches: CoveredTouches) = Column {
    CoveredTouchNotice(touches)
    Para(stringResource(R.string.avoid_lead), quiet = true)
    val saved = view?.apps?.saved as? SavedAvoidList.None ?: return@Column
    Banner(
        stringResource(if (saved.isUnreadable) R.string.avoid_unreadable else R.string.avoid_needed),
        Modifier.padding(top = Dimens.itemGap),
        icon = Glyphs.warning,
    )
}

private fun LazyListScope.appLists(view: AvoidListView, search: String, onChoose: (Set<String>) -> Unit) {
    val avoided = filterByName(view.apps.avoided, search)
    val others = filterByName(view.apps.others, search)
    if (avoided.isEmpty() && others.isEmpty()) item(key = "none") { EmptyState(stringResource(KitR.string.apps_none_match)) }
    appGroup(R.string.avoided_heading, avoided, view, onChoose)
    appGroup(if (view.apps.avoided.isEmpty()) R.string.all_apps_heading else R.string.other_apps_heading, others, view, onChoose)
}

private fun LazyListScope.appGroup(heading: Int, lines: List<PickerLine>, view: AvoidListView, onChoose: (Set<String>) -> Unit) {
    if (lines.isEmpty()) return
    item(key = heading) { SectionLabel(stringResource(heading)) }
    itemsIndexed(lines, key = { _, line -> line.choice.packageName }) { index, line ->
        val app = line.choice
        GroupItem(index, lines.size) {
            CheckRow(
                app.label,
                isChecked = app.packageName in view.choice.chosen,
                onChange = { onChoose(view.choice.toggle(app.packageName, it)) },
                subtitle = toWrappingName(app.packageName).takeIf { line.hasSharedLabel },
                leading = { AppIcon(app.packageName, ScreenLog::recordFailure) },
                enabled = !view.isBusy,
            )
        }
    }
}

@Composable
private fun Notes(view: AvoidListView, onOpenNotices: () -> Unit) = Column {
    val missing = view.apps.missingCount
    if (missing > 0) Para(pluralStringResource(R.plurals.avoided_missing, missing, missing), quiet = true, top = Dimens.itemGap)
    Para(stringResource(R.string.avoid_scope), quiet = true, top = Dimens.itemGap)
    if (view.arePauseNoticesOff && !view.choice.isFirst) Group(Modifier.padding(top = Dimens.section)) {
        item {
            ListRow(
                stringResource(R.string.pause_notices),
                value = stringResource(R.string.pause_notices_off),
                onClick = onOpenNotices,
            )
        }
    }
}

@Composable
private fun SaveButton(view: AvoidListView, onSave: () -> Unit, modifier: Modifier = Modifier) = Column(modifier) {
    if (view.hasFailed) Para(
        stringResource(R.string.selection_failed),
        Modifier.padding(bottom = Dimens.itemGap).semantics { liveRegion = LiveRegionMode.Polite },
        color = ReceptorTheme.colors.danger,
    )
    val count = view.choice.chosen.size
    val text = when {
        count > 0 -> pluralStringResource(R.plurals.avoid_save, count, count)
        view.choice.isFirst -> stringResource(R.string.avoid_save_none_first)
        else -> stringResource(R.string.avoid_save_none)
    }
    FilledButton(text, onSave, Modifier.fillMaxWidth(), icon = Glyphs.fingerprint, enabled = view.choice.canSave && !view.isBusy)
}
