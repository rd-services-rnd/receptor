package app.receptor.broker.ui

import app.receptor.uikit.page.WorkingRow
import app.receptor.uikit.page.EmptyState
import app.receptor.uikit.page.GroupItem
import app.receptor.uikit.page.ListRow
import app.receptor.uikit.sheet.Sheet
import app.receptor.uikit.sheet.SheetTitle
import app.receptor.uikit.theme.Dimens
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.Alignment
import app.receptor.uikit.theme.ReceptorTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.receptor.broker.BrokerApp
import app.receptor.broker.apps.listPickableApps
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.res.stringResource
import app.receptor.broker.R

private val APP_LIST_HEIGHT = 480.dp

@Composable
internal fun AppPicker(title: String, exclude: Set<String>, onDismiss: () -> Unit, onPick: (String, String) -> Unit) {
    val app = BrokerApp.of(LocalContext.current)
    val all by produceState<List<Pair<String, String>>?>(null) { value = withContext(Dispatchers.IO) { listPickableApps(app) } }
    AppPickerSheet(title, all, exclude, onDismiss, onPick)
}

@Composable
internal fun AppPickerSheet(
    title: String,
    all: List<Pair<String, String>>?,
    exclude: Set<String>,
    onDismiss: () -> Unit,
    onPick: (String, String) -> Unit,
) {
    Sheet(onDismiss) {
        SheetTitle(title, Modifier.padding(start = Dimens.unit, bottom = Dimens.itemGap))
        AppList(all?.filter { (pkg, _) -> pkg !in exclude }) { pkg, label ->
            ListRow(label, leading = { AppIcon(pkg) }, onClick = { onPick(pkg, label) })
        }
    }
}

@Composable
internal fun AppList(apps: List<Pair<String, String>>?, modifier: Modifier = Modifier, row: @Composable (packageName: String, label: String) -> Unit) {
    Box(modifier.fillMaxWidth().height(APP_LIST_HEIGHT)) {
        when {
            apps == null -> WorkingRow(stringResource(R.string.common_finding_apps))
            apps.isEmpty() -> EmptyState(stringResource(R.string.common_no_other_apps))
            else -> {
                val scroll = rememberLazyListState()
                LazyColumn(state = scroll) {
                    itemsIndexed(apps, key = { _, (packageName, _) -> packageName }) { index, (packageName, label) ->
                        GroupItem(index, apps.size) { row(packageName, label) }
                    }
                }
                if (scroll.canScrollForward) HorizontalDivider(Modifier.align(Alignment.BottomCenter), Dimens.divider, ReceptorTheme.colors.edge)
            }
        }
    }
}
