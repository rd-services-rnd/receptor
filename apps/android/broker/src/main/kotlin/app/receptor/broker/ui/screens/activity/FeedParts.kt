package app.receptor.broker.ui.screens.activity

import app.receptor.broker.problems.findLogAlteration
import app.receptor.uikit.page.Trailing
import app.receptor.uikit.page.Group
import app.receptor.uikit.page.ListRow
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.FlowRow
import app.receptor.uikit.control.OutlinedButton
import app.receptor.uikit.control.Pill
import app.receptor.uikit.control.TonalButton
import app.receptor.uikit.control.measurePillWidth
import app.receptor.uikit.page.CodeBlock
import app.receptor.uikit.page.Gap
import app.receptor.uikit.sheet.Sheet
import app.receptor.uikit.sheet.SheetTitle
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.Glyphs
import app.receptor.uikit.theme.Icon
import app.receptor.uikit.theme.ReceptorTheme
import app.receptor.uikit.theme.tabular
import app.receptor.broker.*
import app.receptor.broker.ui.*
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.receptor.broker.activity.ActivityFeed.Kind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val ACTION_BESIDE_MAX_SHARE = 0.5f

internal fun isFeedActionBelow(actionWidth: Dp, rowWidth: Dp): Boolean = actionWidth > rowWidth * ACTION_BESIDE_MAX_SHARE

@Composable
private fun KindIcon(kind: Kind) {
    val c = ReceptorTheme.colors
    when (kind) {
        Kind.RECEPTOR -> Mark(24.dp)
        else -> Icon(
            when (kind) {
                Kind.READ -> Glyphs.eye
                Kind.ACTED -> Glyphs.hand
                Kind.LEFT -> Glyphs.upRight
                Kind.ASKED -> Glyphs.question
                Kind.REFUSED -> Glyphs.barred
                Kind.JOB, Kind.SHELL, Kind.COMMAND -> Glyphs.prompt
                Kind.YOU -> Glyphs.person
                Kind.RECEPTOR -> Glyphs.mark
            },
            tint = if (kind == Kind.REFUSED) c.danger else c.text2,
        )
    }
}

internal fun undoHealthChangeWithoutFingerprintBecauseUndoOnlyNarrows(app: BrokerApp, context: Context, undoId: String) {
    app.scope.launch {
        val msg = BrokerLog.catchAndRecordFailureRethrowingCancellation("Health undo failed") { app.health.apply(undoId) }
            .getOrElse { context.getString(R.string.activity_undo_failed) }
        withContext(Dispatchers.Main) { Toast.makeText(context, msg, Toast.LENGTH_SHORT).show() }
    }
}

@Composable
internal fun FeedRow(app: BrokerApp, fixes: FixActions, item: FeedItem, whenText: String, tick: Long, onOpen: (FeedItem) -> Unit) {
    val c = ReceptorTheme.colors
    val context = LocalContext.current
    val l = item.line
    val action = remember(app, fixes, context, l, tick) { feedActionFor(app, fixes, context, l) }
    val actionWidth = action?.let { measurePillWidth(it.first) }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val isActionBelow = actionWidth != null && isFeedActionBelow(actionWidth, maxWidth)
        ListRow(
            item.sentence(context),
            subtitle = item.second(context),
            subtitleTint = item.toSecondTint(),
            leading = { KindIcon(l.kind) },
            trailing = action?.takeUnless { isActionBelow }?.let { Trailing.Pill(it.first, onClick = it.second) },
            below = {
                Text(stringResource(R.string.common_agent_line, l.who, whenText), style = ReceptorTheme.type.small.tabular(), color = c.text2)
                if (action != null && isActionBelow) Pill(action.first, action.second, Modifier.padding(top = Dimens.unit))
            },
            onClick = { onOpen(item) },
        )
    }
}

@Composable
private fun FeedItem.toSecondTint(): Color = when {
    line.pendingRequestId != null -> ReceptorTheme.colors.ask
    failedExecCount > 0 -> ReceptorTheme.colors.danger
    else -> ReceptorTheme.colors.text2
}

@Composable
internal fun EntrySheet(app: BrokerApp, fixes: FixActions, item: FeedItem, tick: Long, onDismiss: () -> Unit) {
    val c = ReceptorTheme.colors
    val context = LocalContext.current
    val l = item.line
    Sheet(onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
            SheetTitle(item.sentence(context))
            val meta = listOfNotNull(l.who, "${dayWord(l.at, context::getStringWithArgs)} ${clockSeconds(context, l.at)}", l.durationMs?.takeIf { it >= 1_000 }?.let { secs(context, it) }).joinToString(" · ")
            Text(meta, style = ReceptorTheme.type.small.tabular(), color = c.text2, modifier = Modifier.padding(top = Dimens.unit))
            item.second(context)?.let { Text(it, style = ReceptorTheme.type.small, color = item.toSecondTint()) }
            if (item.hasUnsaidFailure) Text(stringResource(R.string.activity_entry_failed), style = ReceptorTheme.type.small, color = c.danger)
        }
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            EntryDetails(app, fixes, item, tick, onDismiss)
        }
    }
}

@Composable
private fun EntryDetails(app: BrokerApp, fixes: FixActions, item: FeedItem, tick: Long, onDismiss: () -> Unit) {
    val c = ReceptorTheme.colors
    val context = LocalContext.current
    val l = item.line
    val action = remember(app, fixes, context, l) { feedActionFor(app, fixes, context, l) }
    EntryItems(app, fixes, item, tick, onDismiss)
    Gap(16.dp)
    if (l.steps.isNotEmpty()) {
        Column(Modifier.padding(horizontal = 4.dp)) {
            l.steps.forEachIndexed { i, s ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("${i + 1}", style = ReceptorTheme.type.small.tabular(), color = c.text2, modifier = Modifier.width(24.dp))
                    Column(Modifier.weight(1f)) {
                        Text(s.sentence, style = ReceptorTheme.type.body, color = c.text)
                        if (!s.ok) Text(s.reason ?: stringResource(R.string.activity_not_done), style = ReceptorTheme.type.small, color = c.danger)
                    }
                    Icon(if (s.ok) Glyphs.tick else Glyphs.barred, tint = if (s.ok) c.ok else c.danger, size = 20.dp)
                }
            }
        }
        Gap(12.dp)
    }
    val commandLines = if (item.execs.size > 1) item.execs else listOf(l)
    val commands = commandLines.mapNotNull { it.command }
    if (commands.isNotEmpty()) {
        Column {
            commands.forEachIndexed { i, command ->
                if (i > 0) Gap(8.dp)
                CodeBlock(command)
            }
        }
        Gap(12.dp)
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Dimens.labelGap), verticalArrangement = Arrangement.spacedBy(Dimens.labelGap)) {
        action?.let { (label, run) -> TonalButton(label, { onDismiss(); run() }) }
        val clipLabel = stringResource(R.string.connect_command)
        if (commands.isNotEmpty()) OutlinedButton(countedStringResource(R.string.activity_copy_command, R.string.activity_copy_commands, commands.size), { copy(context, clipLabel, commands.joinToString("\n")) }, icon = Glyphs.copy)
    }
    val isLogAltered = remember(app) { findLogAlteration(app) != null }
    if (isLogAltered && l.seq > 0) {
        Text(
            stringResource(R.string.activity_entry_in_log, count(l.seq)),
            style = ReceptorTheme.type.small.tabular(),
            color = c.text2,
            modifier = Modifier.padding(start = 4.dp, top = 12.dp),
        )
    }
}

private fun secs(context: Context, ms: Long): String =
    if (ms < 10_000) String.format(java.util.Locale.getDefault(), context.getString(R.string.feed_seconds_tenths), ms / 1000.0) else span(ms, context::getStringWithArgs)

@Composable
internal fun RecentFeed(app: BrokerApp, fixes: FixActions, days: List<FeedDay>, tick: Long, onOpen: (FeedItem) -> Unit) {
    val context = LocalContext.current
    Group {
        days.flatMap { it.items }.forEach { item { FeedRow(app, fixes, it, clockOnDay(context, it.line.at), tick, onOpen) } }
    }
}
