package app.receptor.broker.ui.screens.settings

import app.receptor.uikit.page.PageListArea
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import app.receptor.uikit.page.BarAction
import app.receptor.uikit.page.GroupItem
import app.receptor.uikit.page.ListRow
import app.receptor.broker.ui.Nav
import app.receptor.uikit.theme.ReceptorTheme
import app.receptor.uikit.page.PageTitle
import app.receptor.uikit.page.collapsesTitle
import app.receptor.uikit.page.rememberTitleCollapse
import app.receptor.broker.ui.dayHeading
import app.receptor.uikit.page.scrolled
import receptor.core.history.buildHistoryRows
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.modules.historyModule
import app.receptor.uikit.page.Para
import app.receptor.uikit.page.SectionLabel
import app.receptor.broker.ui.historyDuration
import app.receptor.broker.ui.rememberFingerprint
import app.receptor.broker.ui.clockSeconds
import app.receptor.broker.ui.getStringWithArgs
import app.receptor.uikit.sheet.ConfirmSheet
import app.receptor.uikit.sheet.SheetAction
import app.receptor.uikit.sheet.SheetLead
import app.receptor.uikit.theme.Dimens
import kotlinx.coroutines.launch
import receptor.core.history.HistoryEvent
import receptor.core.history.HistoryStore
import receptor.core.modules.ModuleInterface.Standard

@Composable
internal fun ConnectionHistoryScreen(app: BrokerApp, nav: Nav) {
    val store = app.connectionHistory
    val rows by store.events.collectAsState()
    val context = LocalContext.current
    val title = stringResource(R.string.connection_history_title)
    val clear = stringResource(R.string.connection_history_clear)
    val days = remember(rows) { buildHistoryRows(rows).groupBy { dayHeading(it.event.atMs, context::getStringWithArgs) } }
    val scroll = rememberLazyListState()
    var isClearOpen by remember { mutableStateOf(false) }
    val action = if (days.isEmpty()) null else BarAction(label = clear) { isClearOpen = true }
    val collapse = rememberTitleCollapse()
    Column(Modifier.fillMaxSize().background(ReceptorTheme.colors.bg).collapsesTitle(collapse)) {
        PageTitle(title, onUp = { nav.pop() }, collapse, scrolled = scroll.scrolled, action = action)
        PageListArea { padding ->
            LazyColumn(Modifier.fillMaxSize(), scroll, padding) {
                if (days.isEmpty()) item {
                    Para(stringResource(R.string.connection_history_empty), quiet = true)
                }
                days.forEach { (day, entries) ->
                    item {
                        SectionLabel(day)
                    }
                    itemsIndexed(entries) { index, row ->
                        val stamp = clockSeconds(context, row.event.atMs)
                        val label = row.event.label(app)
                        val result = row.visibleResult?.let { stringResource(R.string.common_agent_line, label, it.label(app)) }
                        val duration = row.durationMs?.let { context.historyDuration(it) }
                        val subtitle = if (duration == null) stamp else stringResource(R.string.feed_with_duration, stamp, duration)
                        GroupItem(index, entries.size) {
                            ListRow(result ?: label, subtitle = subtitle)
                        }
                    }
                }
            }
        }
    }
    if (isClearOpen) ClearHistorySheet(store) { isClearOpen = false }
}

@Composable
private fun ClearHistorySheet(store: HistoryStore, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val fingerprint = rememberFingerprint()
    val clear = stringResource(R.string.connection_history_clear)
    val title = stringResource(R.string.connection_history_title)
    var hasFailed by remember { mutableStateOf(false) }
    val action = SheetAction(clear, SheetAction.Kind.FINGERPRINT, dismissOnClick = false, isEnabled = true) {
        hasFailed = false
        fingerprint.ask(clear, title) {
            scope.launch { if (store.clear()) onDismiss() else hasFailed = true }
        }
    }
    ConfirmSheet(stringResource(R.string.connection_history_clear_ask), action, onDismiss) {
        SheetLead(stringResource(R.string.connection_history_clear_line))
        if (hasFailed) {
            Para(
                stringResource(R.string.connection_history_clear_failed),
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                top = Dimens.itemGap,
                color = ReceptorTheme.colors.danger,
            )
        }
    }
}

private fun HistoryEvent.label(app: BrokerApp): String {
    fun text(id: Int) = app.getString(id)
    fun pair(first: String, second: Int?) =
        if (second == null) first else app.getString(R.string.common_agent_line, first, text(second))
    return when (this) {
        is HistoryEvent.ProcessStarted -> pair(text(R.string.connection_history_app_started), when (lastStop) {
            HistoryEvent.LastStop.UPDATED -> R.string.connection_history_updated
            HistoryEvent.LastStop.STOPPED_BY_OWNER -> R.string.connection_history_owner
            HistoryEvent.LastStop.STOPPED_BY_SYSTEM -> R.string.connection_history_system
            HistoryEvent.LastStop.LOW_MEMORY -> R.string.connection_history_memory
            HistoryEvent.LastStop.CRASH -> R.string.connection_history_crash
            HistoryEvent.LastStop.NOT_RESPONDING -> R.string.connection_history_hang
            HistoryEvent.LastStop.FIRST_START, HistoryEvent.LastStop.UNKNOWN -> null
        })
        is HistoryEvent.SocketOpened -> text(R.string.connection_history_opened)
        is HistoryEvent.SocketClosed -> text(if (reason == HistoryEvent.Reason.REPLACED) R.string.connection_history_reconnected
            else R.string.connection_history_disconnected)
        is HistoryEvent.NetworkChanged -> {
            val name = when (network) {
                HistoryEvent.Network.WIFI -> R.string.connection_history_wifi
                HistoryEvent.Network.MOBILE -> R.string.connection_history_mobile
                HistoryEvent.Network.VPN -> R.string.connection_history_vpn
                HistoryEvent.Network.OTHER -> R.string.connection_history_other
                HistoryEvent.Network.NONE -> return text(R.string.connection_history_offline)
            }
            pair(text(name), if (isWorking) null else R.string.connection_history_no_internet)
        }
        is HistoryEvent.RequestArrived -> text(when (route) {
            HistoryEvent.Route.MCP -> R.string.connection_history_agent
            HistoryEvent.Route.FILE -> R.string.connection_history_file
            HistoryEvent.Route.CONTROLS -> R.string.connection_history_control
            else -> R.string.connection_history_arrived
        })
        is HistoryEvent.ReplyStarted -> text(R.string.connection_history_started)
        is HistoryEvent.ReplyEnded -> text(when (outcome) {
            HistoryEvent.Outcome.TIMED_OUT -> R.string.connection_history_timeout
            HistoryEvent.Outcome.FAILED -> R.string.connection_history_failed
            HistoryEvent.Outcome.UNREACHABLE -> R.string.connection_history_lost
            HistoryEvent.Outcome.OK -> R.string.connection_history_ended
        })
        is HistoryEvent.RequestCancelled -> text(R.string.connection_history_cancelled)
        is HistoryEvent.WorkChanged -> text(when (work) {
            HistoryEvent.Work.RUNNING -> R.string.connection_history_running
            HistoryEvent.Work.WAITING_FOR_APPROVAL -> R.string.connection_history_waiting
            HistoryEvent.Work.FINISHED -> R.string.connection_history_finished
        })
        is HistoryEvent.SignInRenewal -> text(when (renewal) {
            HistoryEvent.Renewal.STARTED -> R.string.connection_history_renewing
            HistoryEvent.Renewal.FINISHED -> R.string.connection_history_renewed
            HistoryEvent.Renewal.REFUSED -> R.string.connection_history_refused
            HistoryEvent.Renewal.INTERRUPTED -> R.string.connection_history_interrupted
        })
        is HistoryEvent.ModuleCalled -> {
            val standard = Standard.entries.single { it.historyModule() == module }
            val label = app.modules.findEndpoint(standard)?.pkg?.label ?: text(R.string.connection_history_module)
            pair(label, when (outcome) {
                HistoryEvent.Outcome.OK -> null
                HistoryEvent.Outcome.FAILED -> R.string.activity_entry_failed
                HistoryEvent.Outcome.TIMED_OUT -> R.string.connection_history_timed_out
                HistoryEvent.Outcome.UNREACHABLE -> R.string.connection_history_unavailable
            })
        }
        is HistoryEvent.PowerChanged -> when {
            isBatterySaverOn -> pair(text(R.string.connection_history_saver), if (isIdle) R.string.connection_history_idle else null)
            isIdle -> text(R.string.connection_history_idle)
            else -> text(R.string.connection_history_normal)
        }
    }
}
