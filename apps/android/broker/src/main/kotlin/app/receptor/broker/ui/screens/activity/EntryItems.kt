package app.receptor.broker.ui.screens.activity

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import app.receptor.broker.BrokerApp
import app.receptor.broker.activity.items.ActivityEntryItems
import app.receptor.broker.activity.items.ActivityItemOpener
import app.receptor.broker.activity.items.ActivityItemOpening
import app.receptor.broker.activity.items.ActivityItemReader
import app.receptor.broker.activity.items.ActivityItemReading
import app.receptor.broker.activity.items.OpenResult
import app.receptor.broker.ui.getStringWithArgs
import app.receptor.uikit.sheet.rememberResumeCount
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import receptor.core.activity.ActivityItem
import receptor.core.activity.Fix

private data class EntryItem(val item: ActivityItem, val connectionId: String)

@Composable
internal fun EntryItems(app: BrokerApp, fixes: FixActions, item: FeedItem, tick: Long, onDismiss: () -> Unit) {
    val resumed = rememberResumeCount()
    var changes by remember { mutableIntStateOf(0) }
    val entries by produceState(emptyList<ActivityEntryItems>(), item, tick, resumed, changes) {
        value = withContext(Dispatchers.IO) { item.entrySeqs.mapNotNull(app.activityReferences::findEntry) }
    }
    val readings = remember(item) { mutableStateMapOf<EntryItem, ActivityItemReading>() }
    val items = entries.flatMap { it.listItems() }.distinct()
    items.groupBy { ActivityItemReader.findLook(it.item) }.forEach { (look, group) ->
        ActivityItemGroup(look, group.size) { index -> ReadItem(app, fixes, group[index], items.size == 1, readKey = tick to resumed, onRead = { readings[group[index]] = it }, onDismiss) }
    }
    entries.distinctBy { it.link?.id }.forEach { entry ->
        val isSharedVersionGone = entry.listItems().any { readings[it]?.isSharedVersionGone == true }
        entry.link?.let { EntryLink(app, it, isSharedVersionGone, onChange = { changes++ }) }
    }
}

private fun ActivityEntryItems.listItems() = items.map { EntryItem(it, connectionId) }

@Composable
private fun ReadItem(
    app: BrokerApp, fixes: FixActions, entry: EntryItem, withPicture: Boolean, readKey: Any,
    onRead: (ActivityItemReading) -> Unit, onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val reader = remember(app) { ActivityItemReader(app) }
    val opener = remember(app) { ActivityItemOpener(app) }
    var problem by remember(entry) { mutableStateOf<OpenResult?>(null) }
    val reading by produceState<ActivityItemReading?>(null, entry, readKey) {
        value = reader.read(entry.item, entry.connectionId, withPicture).also(onRead)
    }
    LaunchedEffect(readKey) { problem = null }
    fun open(opening: ActivityItemOpening) {
        scope.launch { problem = opener.open(context, opening).takeIf { it != OpenResult.OPENED } }
    }
    ActivityItemRow(
        reading, problem, onOpen = ::open,
        findAccessAction = { ability -> fixes.toAction(Fix.AllowAndroidAccess(ability), context::getStringWithArgs).let { (label, run) -> label to { onDismiss(); run() } } },
    )
}
