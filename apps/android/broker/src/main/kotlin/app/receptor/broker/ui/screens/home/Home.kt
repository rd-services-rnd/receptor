package app.receptor.broker.ui.screens.home

import app.receptor.broker.agents.listSignedOutAgentIds
import app.receptor.broker.ui.screens.setup.connectAgent
import app.receptor.uikit.page.pageColumn
import app.receptor.uikit.control.Pill
import app.receptor.uikit.control.QuietButton
import app.receptor.uikit.control.QuietEdge
import app.receptor.uikit.page.Banner
import app.receptor.uikit.page.BannerAction
import app.receptor.uikit.page.EmptyState
import app.receptor.uikit.page.Group
import app.receptor.uikit.page.GroupScope
import app.receptor.uikit.page.ListRow
import app.receptor.uikit.page.Para
import app.receptor.uikit.page.SectionLabel
import app.receptor.uikit.page.scrolled
import app.receptor.uikit.sheet.rememberResumeCount
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.Glyphs
import app.receptor.uikit.theme.ReceptorTheme
import app.receptor.uikit.theme.fadeMotion
import app.receptor.uikit.theme.moveMotion
import app.receptor.broker.ui.*
import receptor.core.policy.PausedBy
import android.content.res.Resources
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import app.receptor.broker.ui.screens.rememberGrantActions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.receptor.broker.abilities.Abilities
import app.receptor.broker.BrokerApp
import app.receptor.broker.connection.getHomeLinkStatus
import app.receptor.broker.R
import receptor.core.auth.Connection
import receptor.core.connection.HomeLinkStatus
import receptor.core.connection.HomeLine
import receptor.core.connection.findLastUsedAt
import app.receptor.broker.ui.screens.activity.EntrySheet
import app.receptor.broker.ui.screens.activity.RecentFeed
import app.receptor.broker.ui.screens.activity.FeedItem
import app.receptor.broker.ui.screens.activity.lastFive
import app.receptor.broker.ui.screens.activity.rememberFixActions
import app.receptor.broker.ui.screens.agent.DisconnectAgentSheet
import app.receptor.broker.ui.screens.agent.DisconnectAllSheet
import app.receptor.broker.ui.screens.agent.connectionRows
import app.receptor.broker.ui.screens.agent.listConnectingLines
import app.receptor.broker.ui.screens.agent.listModeTitles
import app.receptor.broker.ui.screens.agent.listPausedAgentIds
import app.receptor.broker.ui.screens.agent.rememberAgentResume

private const val SILENT_CARD_RECHECK_MS = 30_000L

internal val HOME_SWITCH_LABEL: Int = R.string.common_receptor

internal fun connectionLine(res: Resources, c: Connection, modeTitle: String?, paused: Boolean, triggers: Int): String {
    val parts = listOfNotNull(modeTitle).toMutableList()
    parts += when {
        paused -> res.getString(R.string.home_connection_kept)
        else -> c.findLastUsedAt()?.let { ago(it, res::getStringWithArgs) } ?: res.getString(R.string.home_connection_not_used_yet)
    }
    if (triggers > 0 && !paused) parts += res.getCountedString(R.string.connections_triggers_one, R.string.connections_triggers_other, triggers, triggers)
    return parts.joinToString(" · ")
}

@Composable
fun HomeScreen(app: BrokerApp, nav: Nav, tick: Long) {
    val c = ReceptorTheme.colors
    val context = LocalContext.current
    val resumed = rememberResumeCount()
    val resume = rememberAgentResume(app)
    val asker = rememberPermissionAsker(app)
    val fixes = rememberFixActions(app, nav, asker, tick)
    val scroll = rememberScrollState()
    ScrollToTopOnReselect(nav, scroll::animateScrollToTop)
    var expanded by rememberSaveable { mutableStateOf(false) }
    var isPauseSheetOpen by rememberSaveable { mutableStateOf(false) }
    var isDisconnectAllOpen by rememberSaveable { mutableStateOf(false) }
    var disconnectingId by rememberSaveable { mutableStateOf<String?>(null) }
    var openEntry by remember { mutableStateOf<FeedItem?>(null) }

    val paused = remember(tick, resumed) { app.access.isPaused() }
    LaunchedEffect(paused) { if (paused) isPauseSheetOpen = false }
    val setupDone = remember(tick, resumed) { app.prefs.setupDone }
    var clock by remember { mutableIntStateOf(0) }
    RepeatWhileResumed(SILENT_CARD_RECHECK_MS) { clock++ }
    val conns = remember(tick, resumed, clock) { app.auth.connections() }
    val modes = remember(tick, resumed) { listModeTitles(app) }
    val pausedIds = remember(tick, resumed, conns) { listPausedAgentIds(app, conns) }
    val signedOutIds = remember(tick, resumed, clock, conns) { listSignedOutAgentIds(app, conns) }
    val shellStatus = remember(tick, resumed, clock) { app.shell.status() }
    val linkStatus = remember(paused, setupDone, shellStatus, tick, resumed, clock) {
        app.getHomeLinkStatus(shellStatus)
    }
    LaunchedEffect(linkStatus) {
        if (linkStatus is HomeLinkStatus.Waiting) {
            kotlinx.coroutines.delay(linkStatus.recheckInMs)
            clock++
        }
    }
    val linkHeader = remember(linkStatus, context) {
        buildHomeLinkHeader(linkStatus, app.relayChoice.findOwnServerHost()) { id, arg -> if (arg == null) context.getString(id) else context.getString(id, arg) }
    }
    val facts = remember(tick, resumed, clock) { Abilities.getGrantFacts(app) }
    val chosen = remember(tick, resumed, clock) { Abilities.listChosen(app) }
    val grants = rememberGrantActions(app)
    val unfinished = remember(tick, resumed, clock, shellStatus, conns) { listUnfinishedSetup(app, conns, shellStatus.readyConnections) }
    SettleSetup(app, conns, shellStatus.readyConnections, tick)
    val connectingLines = remember(tick, resumed, clock, shellStatus, conns) { listConnectingLines(conns, shellStatus.readyConnections, app.clock.now()) }
    val saved = remember(unfinished, facts, chosen, paused, pausedIds, signedOutIds) { if (paused) null else findSavedQuestion(app, unfinished, pausedIds + signedOutIds) }
    val cards = remember(tick, resumed, clock, shellStatus, conns, signedOutIds, unfinished, linkStatus) {
        needsYou(app, nav, fixes, grants::requestNotifications, context, shellStatus, conns, signedOutIds, unfinished, linkStatus, Abilities.listNeedingAccess(facts, chosen)) { disconnectingId = it.id }
    }
    val abilities = remember(facts, chosen) { Abilities.toOwnerOrder(Abilities.listUsable(facts, chosen)) }
    val feed = remember(tick, cards) { lastFive(app, cards.mapNotNullTo(HashSet()) { it.fix }) }

    val pausedBy = app.access.findPausedBy()
    val line = when {
        pausedBy != null -> buildPausedLine(pausedBy, app.access.pausedAtMs(), { clockOnDay(context, it) }) { id, args -> context.getStringWithArgs(id, args) }
        !setupDone -> stringResource(R.string.home_finish_setup)
        else -> HomeLine.build(conns.filterNot { it.id in connectingLines }, pausedIds, signedOutIds).text()
    }

    Column(Modifier.fillMaxSize().background(c.bg)) {
        HomeTopBar(onSettings = { nav.push(Route.Settings) }, scrolled = scroll.scrolled)
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(scroll)
                .navigationBarsPadding()
                .pageColumn()
                .padding(start = Dimens.margin, end = Dimens.margin, bottom = Dimens.section),
        ) {
            StateHeader(
                on = !paused,
                line = line,
                switchLabel = stringResource(HOME_SWITCH_LABEL),
                onToggle = { on -> if (on) app.resume() else app.pause(PausedBy.HERE) },
                switchEnabled = setupDone || paused,
                action = if (setupDone && !paused) {
                    { Pill(stringResource(R.string.connections_pause), { isPauseSheetOpen = true }) }
                } else null,
            )
            AnimatedVisibility(paused && conns.isNotEmpty(), enter = fadeIn(fadeMotion()) + expandVertically(moveMotion()), exit = fadeOut(fadeMotion()) + shrinkVertically(moveMotion())) {
                Column {
                    val signIn = if (conns.size == 1) {
                        stringResource(R.string.home_resume_sign_in_one)
                    } else {
                        stringResource(R.string.home_resume_sign_in_many)
                    }
                    Para(signIn, quiet = false, modifier = Modifier.padding(bottom = 4.dp))
                    QuietButton(stringResource(R.string.common_disconnect_everything), { isDisconnectAllOpen = true }, edge = QuietEdge.START)
                }
            }

            val broken = linkHeader?.let { header ->
                val actions = if (header.canLinkAgain) listOf(BannerAction(stringResource(R.string.home_link_again)) { nav.pushAddress() }) else emptyList()
                NeedsYou(header.title, header.line, header.tone, actions, need = Need.BROKEN)
            }
            val needs = HomeNeeds.build(listOfNotNull(broken) + cards, rememberRiskContent(app, tick), expanded)
            Column(verticalArrangement = Arrangement.spacedBy(Dimens.stackGap)) {
                needs.shown.forEach { card -> Banner(card.title, text = card.text, tone = card.tone, actions = card.actions) }
                needs.risk?.let { RiskCard(it, nav, asker) }
                val hidden = needs.hidden
                if (hidden > 0) {
                    Group {
                        item {
                            ListRow(
                                countedStringResource(R.string.home_more_cards_one, R.string.home_more_cards_other, hidden, hidden),
                                onClick = { expanded = true },
                            )
                        }
                    }
                }
            }

            SectionLabel(stringResource(R.string.abilities_agents), action = stringResource(R.string.common_see_all), onAction = { nav.push(Route.Connections) })
            val agentRows: GroupScope.() -> Unit = {
                connectionRows(app, nav, conns, modes, pausedIds, signedOutIds, connectingLines, resume, singleLineSubtitle = true) { connection, mode ->
                    val used = connection.findLastUsedAt()?.let { ago(it, context::getStringWithArgs) } ?: stringResource(R.string.home_connection_not_used_yet)
                    if (mode == null) used else stringResource(R.string.common_agent_line, mode, used)
                }
            }
            val connectRow: GroupScope.() -> Unit = {
                item {
                    ListRow(
                        stringResource(R.string.common_connect_agent),
                        icon = Glyphs.plus,
                        onClick = { connectAgent(app, nav) },
                    )
                }
            }
            if (saved == null) {
                Group {
                    agentRows()
                    connectRow()
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(Dimens.stackGap)) {
                    Group(content = agentRows)
                    SavedQuestionCard(app, nav, saved, isNamed = conns.size > 1)
                    Group(content = connectRow)
                }
            }

            ThisPhoneCard(abilities, nav)

            SectionLabel(stringResource(R.string.home_activity), action = stringResource(R.string.common_see_all), onAction = { nav.push(Route.Activity()) })
            if (feed.isEmpty()) {
                EmptyState(stringResource(R.string.activity_empty))
            } else {
                RecentFeed(app, fixes, feed, tick) { openEntry = it }
            }
        }
    }
    openEntry?.let { EntrySheet(app, fixes, it, tick) { openEntry = null } }
    if (isPauseSheetOpen && !paused) {
        PauseSheet(app, conns, modes, pausedIds, tick) { isPauseSheetOpen = false }
    }
    if (isDisconnectAllOpen) {
        DisconnectAllSheet(app, conns) { isDisconnectAllOpen = false }
    }
    conns.firstOrNull { it.id == disconnectingId }?.let { conn ->
        DisconnectAgentSheet(app, conn, onDismiss = { disconnectingId = null })
    }
}

@Composable
private fun HomeLine.text(): String = when (this) {
    HomeLine.Empty -> stringResource(R.string.common_nothing_connected)
    is HomeLine.Unused -> countedStringResource(R.string.home_agents_unused_one, R.string.home_agents_unused_other, agents, agents)
    is HomeLine.Used -> countedStringResource(R.string.home_agents_used_one, R.string.home_agents_used_other, agents, agents, ago(lastUsedAtMs, LocalContext.current::getStringWithArgs))
    is HomeLine.PausedAgents -> stringResource(R.string.home_active_and_paused, active, paused)
    is HomeLine.SignedOut -> stringResource(R.string.home_active_and_signed_out, active, signedOut)
    is HomeLine.PausedAndSignedOut -> stringResource(R.string.home_active_paused_and_signed_out, active, paused, signedOut)
}
