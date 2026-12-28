package app.receptor.broker.ui.screens.activity

import app.receptor.broker.problems.findLogAlteration
import app.receptor.uikit.page.GroupItem
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.lazy.itemsIndexed
import app.receptor.uikit.control.MenuChip
import app.receptor.uikit.page.WorkingRow
import app.receptor.uikit.control.Chip
import app.receptor.uikit.control.QuietButton
import app.receptor.uikit.page.Banner
import app.receptor.uikit.page.BannerTone
import app.receptor.uikit.page.EmptyState
import app.receptor.uikit.page.ListRow
import app.receptor.uikit.page.Para
import app.receptor.uikit.page.RadioRow
import app.receptor.uikit.page.SectionLabel
import app.receptor.uikit.page.PageListArea
import app.receptor.uikit.page.PageTitle
import app.receptor.uikit.page.collapsesTitle
import app.receptor.uikit.page.rememberTitleCollapse
import app.receptor.uikit.page.scrolled
import app.receptor.uikit.sheet.Sheet
import app.receptor.uikit.sheet.SheetTitle
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.Glyphs
import app.receptor.uikit.theme.ReceptorTheme
import app.receptor.broker.agents.OwnerPermissions
import app.receptor.broker.storage.SqlAuditStore
import receptor.core.policy.ModeText
import app.receptor.broker.*
import app.receptor.broker.ui.*
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.receptor.broker.activity.ActivityFeed
import app.receptor.broker.activity.ActivityFeed.Kind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import receptor.core.activity.ActivityBody
import receptor.core.activity.ActivityPaging
import receptor.core.activity.ActivityWho
import receptor.core.auth.Connection

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ActivityScreen(app: BrokerApp, nav: Nav, filter: String, who: String?, isTab: Boolean, tick: Long) {
    val c = ReceptorTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val fixes = rememberFixActions(app, nav, rememberPermissionAsker(app), tick)
    var chosen by rememberSaveable { mutableStateOf(filter) }
    var whoChosen by rememberSaveable { mutableStateOf(who) }
    var readLimit by rememberSaveable { mutableIntStateOf(ActivityPaging.ROWS_PER_READ) }
    var shown by rememberSaveable { mutableIntStateOf(ActivityPaging.LINES_PER_PAGE) }
    var open by remember { mutableStateOf<FeedItem?>(null) }
    var picking by remember { mutableStateOf(false) }
    var checkResult by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var checking by remember { mutableStateOf(false) }

    val page by produceState<ActivityFeed.Page?>(null, tick, readLimit) {
        value = withContext(Dispatchers.IO) { app.activity.readPage(readLimit) }
    }
    val all = page?.lines
    val connections = remember(tick) { app.auth.connections() }
    val anyAgentRunsCode = remember(tick) { OwnerPermissions.anyAgentRunsCode(app) }
    val logAlteration = remember(tick, checkResult) { findLogAlteration(app) }

    val filtered = remember(all, chosen, whoChosen) {
        all.orEmpty().filter { l ->
            (chosen != "look" || l.worthALook) && (chosen != "acted" || l.acted) && (whoChosen == null || l.actor == whoChosen)
        }
    }
    val days = remember(filtered, shown) { groupFeed(filtered.take(shown)) }
    val rows = remember(days) {
        val seen = HashMap<String, Int>()
        fun key(base: String): String { val n = seen.merge(base, 1, Int::plus)!!; return if (n == 1) base else "$base#$n" }
        buildList {
            days.forEach { day ->
                add(FeedEntry.Heading(key("d${day.at}"), day.at))
                day.items.forEachIndexed { index, item ->
                    add(FeedEntry.Row(key("i${item.line.seq}:${item.line.at}:${item.line.pendingRequestId}"), item, index, day.items.size))
                }
            }
        }
    }
    val listState = rememberLazyListState()
    ScrollToTopOnReselect(nav) { listState.animateScrollToItem(0) }

    fun runCheck() {
        if (checking) return
        checking = true
        scope.launch {
            val r = withContext(Dispatchers.IO) {
                val v = app.auditCheck.verifyAndStore()
                val first = BrokerLog.catchAndRecordFailure("Audit verification failed") {
                    SqlAuditStore(app.db).firstRecordedAtMsOrZero()
                }.getOrDefault(0L)
                if (v.ok) true to (if (first > 0) context.getString(R.string.activity_log_whole_since, count(v.entries), date(first))
                    else context.getString(R.string.activity_log_whole, count(v.entries)))
                else false to context.getString(R.string.activity_log_altered_at, count(v.firstBadSeq ?: 0))
            }
            checking = false
            checkResult = r
            app.changed()
        }
    }

    val collapse = rememberTitleCollapse()
    Column(Modifier.fillMaxSize().background(c.bg).collapsesTitle(collapse)) {
        PageTitle(stringResource(R.string.home_activity), onUp = nav.findUp(isTab), collapse, scrolled = listState.scrolled)
        PageListArea { padding ->
            LazyColumn(Modifier.fillMaxSize(), listState, padding) {
                item("chips") {
                    val whoName = resolveWhoChipText(whoChosen, connections) { context.getString(it) }
                    FlowRow(
                        Modifier.fillMaxWidth().padding(bottom = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(Dimens.unit),
                    ) {
                        Chip(stringResource(R.string.activity_all), chosen == "all" && whoChosen == null, { chosen = "all"; whoChosen = null })
                        Chip(stringResource(R.string.activity_worth_a_look), chosen == "look", { chosen = if (chosen == "look") "all" else "look" })
                        Chip(stringResource(R.string.activity_acted), chosen == "acted", { chosen = if (chosen == "acted") "all" else "acted" })
                        MenuChip(whoName, whoChosen != null, { picking = true })
                    }
                }
                logAlteration?.let { alteration ->
                    item("altered") {
                        val at = alteration.firstBadSeq
                        Banner(
                            at?.let { stringResource(R.string.activity_log_altered_at, count(it)) } ?: stringResource(R.string.activity_log_altered),
                            text = stringResource(R.string.problem_activity_changed_text),
                            tone = BannerTone.Danger, icon = Glyphs.warning, modifier = Modifier.padding(vertical = 8.dp),
                        )
                    }
                }
                item("check") {
                    GroupItem(0, 1, Modifier.padding(top = Dimens.labelGap)) {
                        ListRow(
                            stringResource(R.string.activity_check_log_now),
                            subtitle = if (checking) stringResource(R.string.activity_checking_log) else checkResult?.takeIf { it.first }?.second,
                            enabled = !checking,
                            onClick = ::runCheck,
                        )
                    }
                }
                ModeText.findActivityLine(anyAgentRunsCode, filtered.any { it.kind == Kind.SHELL })?.let { item("caption") { Para(it, quiet = true, top = Dimens.unit) } }
                val loaded = page
                if (loaded == null) {
                    item("loading") { WorkingRow(stringResource(R.string.activity_loading), Modifier.padding(top = Dimens.itemGap)) }
                    return@LazyColumn
                }
                val body = ActivityBody.decide(loaded.lines.size, filtered.size, shown, loaded.hasMoreRows)
                when (body.content) {
                    ActivityBody.Content.EMPTY -> item("empty") {
                        EmptyState(stringResource(R.string.activity_empty), Modifier.padding(top = Dimens.itemGap))
                        Para(stringResource(R.string.activity_empty_line), quiet = true)
                    }
                    ActivityBody.Content.NOTHING_MATCHES -> item("none") {
                        EmptyState(
                            stringResource(R.string.activity_nothing_matches), Modifier.padding(top = Dimens.itemGap),
                            action = stringResource(R.string.activity_show_all),
                            onAction = {
                                chosen = "all"
                                whoChosen = null
                            },
                        )
                    }
                    ActivityBody.Content.LINES -> rows.forEach { row ->
                        item(row.key) {
                            when (row) {
                                is FeedEntry.Heading -> SectionLabel(dayHeading(row.at, context::getStringWithArgs))
                                is FeedEntry.Row -> GroupItem(row.index, row.count, Modifier.animateItem()) {
                                    FeedRow(app, fixes, row.item, clock(context, row.item.line.at), tick, onOpen = { open = it })
                                }
                            }
                        }
                    }
                }
                if (body.offersEarlier) {
                    item("earlier") {
                        Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) {
                            QuietButton(stringResource(R.string.activity_show_earlier), {
                                val nextShown = ActivityPaging.nextShownLines(shown)
                                readLimit = ActivityPaging.nextRowLimit(filtered.size, nextShown, readLimit)
                                shown = nextShown
                            })
                        }
                    }
                }
            }
        }
    }

    open?.let { EntrySheet(app, fixes, it, tick) { open = null } }

    if (picking) {
        WhoSheet(buildWhoSheetOptions(whoChosen, connections) { context.getString(it) }, whoChosen, onDismiss = { picking = false }) {
            whoChosen = it
            picking = false
        }
    }
}

private sealed interface FeedEntry {
    val key: String

    data class Heading(override val key: String, val at: Long) : FeedEntry
    data class Row(override val key: String, val item: FeedItem, val index: Int, val count: Int) : FeedEntry
}

@Composable
private fun WhoSheet(options: List<Pair<String?, String>>, chosen: String?, onDismiss: () -> Unit, onChoose: (String?) -> Unit) {
    Sheet(onDismiss) {
        SheetTitle(stringResource(R.string.activity_who), Modifier.padding(start = Dimens.unit, bottom = Dimens.itemGap))
        LazyColumn(Modifier.weight(1f, fill = false).selectableGroup()) {
            itemsIndexed(options) { index, (id, name) ->
                GroupItem(index, options.size) { RadioRow(name, chosen == id, onSelect = { onChoose(id) }) }
            }
        }
    }
}

internal fun resolveWhoChipText(whoChosen: String?, connections: List<Connection>, getText: (Int) -> String): String =
    toWhoLabelText(ActivityWho.findLabel(whoChosen, connections), isChip = true, getText)

internal fun buildWhoSheetOptions(whoChosen: String?, connections: List<Connection>, getText: (Int) -> String): List<Pair<String?, String>> =
    ActivityWho.buildOptions(whoChosen, connections).map { option ->
        option.actor to toWhoLabelText(option.label, isChip = false, getText)
    }

private fun toWhoLabelText(label: ActivityWho.Label, isChip: Boolean, getText: (Int) -> String): String = when (label) {
    ActivityWho.Label.Everyone -> getText(if (isChip) R.string.activity_who else R.string.activity_everyone)
    is ActivityWho.Label.Agent -> label.name
    ActivityWho.Label.RemovedAgent -> getText(R.string.feed_connection_gone)
    ActivityWho.Label.Owner -> getText(R.string.feed_you)
    ActivityWho.Label.Receptor -> getText(R.string.feed_receptor)
}
