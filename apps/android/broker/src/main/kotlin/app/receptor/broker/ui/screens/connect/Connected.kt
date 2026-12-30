package app.receptor.broker.ui.screens.connect

import app.receptor.uikit.page.DecisionPage
import android.content.Context
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.abilities.Abilities
import app.receptor.broker.agents.OwnerPermissions
import app.receptor.broker.approval.SharedAbilityRows
import app.receptor.broker.approval.SignInOffer
import app.receptor.broker.ui.*
import app.receptor.broker.ui.screens.agent.AgentSandboxStatus
import app.receptor.broker.ui.screens.toSharedAbilityNames
import app.receptor.uikit.R as KitR
import app.receptor.uikit.control.FilledButton
import app.receptor.uikit.control.QuietButton
import app.receptor.uikit.control.QuietEdge
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Group
import app.receptor.uikit.page.ListRow
import app.receptor.uikit.page.Para
import app.receptor.uikit.page.QuoteBlock
import app.receptor.uikit.page.SectionLabel
import app.receptor.uikit.theme.Dimens
import kotlinx.coroutines.launch
import receptor.core.abilities.AbilityId
import receptor.core.agents.PhoneToAsk
import receptor.core.auth.Connection
import receptor.core.connect.ConnectClient
import receptor.core.connect.FirstQuestion
import receptor.core.connect.SignInCollection
import receptor.core.connect.SignInPlace
import receptor.core.connection.findLastUsedAt
import receptor.core.policy.ModeText
import receptor.core.setup.UnfinishedSetup

private const val COLLECTION_RECHECK_MS = 2_000L

internal fun finishConnect(nav: Nav, newConnectionId: String, hasConnection: (String) -> Boolean) {
    nav.leaveConnect()
    val showing = nav.current as? Route.Connection
    if (showing != null && !hasConnection(showing.connectionId)) {
        nav.replace(Route.Connection(newConnectionId))
    }
}

@Composable
internal fun Connected(app: BrokerApp, nav: Nav, conn: Connection, client: ConnectClient, tick: Long, place: SignInPlace = SignInPlace.UNKNOWN, tryAgain: (Boolean) -> Unit = {}) {
    var clock by remember { mutableIntStateOf(0) }
    RepeatWhileResumed(COLLECTION_RECHECK_MS) { clock++ }
    val collection = remember(conn, tick, clock) { SignInCollection.decide(conn, app.shell.status().readyConnections, app.clock.now()) }
    when (collection) {
        SignInCollection.WAITING -> return FinishConnecting(conn.name, place) { nav.pop() }
        SignInCollection.MISSED -> return NotCollected(conn.name, place, tryAgain) { nav.pop() }
        SignInCollection.COLLECTED, SignInCollection.UNREPORTED -> Unit
    }
    val record = remember(conn.id, tick) { OwnerPermissions.findAgent(app, conn.id) }
    val shared = remember(conn.id, tick) { Abilities.listChosenForAgent(app, conn.id) }
    val canReadNotifications = remember(conn.id, tick) {
        Abilities.listUsable(Abilities.getGrantFacts(app), shared).any { it.id == AbilityId.NOTIFICATIONS }
    }
    val isFirstUse = rememberSaveable(conn.id) { conn.findLastUsedAt() == null }
    val question = remember(tick) { app.prefs.firstQuestion.takeIf { isFirstUse && !UnfinishedSetup.isAnswered(app.auth.connections().filter { it.id != conn.id }) } }
    val phone = remember(tick) { app.shell.agentPhones.findPhoneToAsk(client) }
    if (client.appHost != null) LaunchedEffect(conn.id) { app.shell.agentPhones.check() }
    val finish = {
        if (question == null || conn.findLastUsedAt() != null) app.prefs.forgetFirstQuestion()
        finishConnect(nav, conn.id) { id -> app.auth.connections().any { it.id == id } }
    }
    val outcome = stringResource(if (collection == SignInCollection.COLLECTED) R.string.connect_is_connected else R.string.connect_approved, conn.name)
    DecisionPage(
        when (question) {
            null -> outcome
            FirstQuestion.HELP_ME_CHOOSE -> stringResource(R.string.setup_ask_ideas, client.agentName)
            else -> stringResource(R.string.setup_ask_title)
        },
        onUp = null,
        actions = {
            if (question == null) FilledButton(stringResource(R.string.connect_done), finish, Modifier.fillMaxWidth())
            else {
                AskButton(app, client, question.toPrompt(phone), phone)
                QuietButton(stringResource(R.string.connect_done), finish, edge = QuietEdge.START)
            }
        },
    ) {
        if (question != null) {
            Para(outcome)
            if (collection == SignInCollection.UNREPORTED) Para(stringResource(R.string.connect_approved_line, conn.name), top = Dimens.labelGap)
            Gap(Dimens.inset)
            if (shared.isEmpty()) Para(stringResource(R.string.setup_ask_nothing_shared))
            else SharedAbilityRows(app.features, shared, remember(tick, question) { SignInOffer.findShared(app, question, conn.id) }) { null }
            record?.let { AgentSandboxStatus(app, conn.id, conn.name, it, tick) }
            Gap(Dimens.itemGap)
            if (phone is PhoneToAsk.Named) Para(phone.label, quiet = true)
            QuoteBlock(question.toPrompt(phone))
            return@DecisionPage
        }
        if (collection == SignInCollection.UNREPORTED) Para(stringResource(R.string.connect_approved_line, conn.name))
        Gap(Dimens.labelGap)
        Group {
            record?.let { item { ListRow(stringResource(R.string.connections_mode), value = ModeText.toTitle(it.view)) } }
            item { ListRow(stringResource(R.string.common_abilities), subtitle = toSharedAbilityNames(app.features, shared).ifEmpty { null }, value = stringResource(R.string.setup_abilities_on, shared.size)) }
        }
        record?.let { AgentSandboxStatus(app, conn.id, conn.name, it, tick) }
        SectionLabel(toTryItLine(stringResource(R.string.connect_try_it), conn, client))
        QuoteBlock(stringResource(if (canReadNotifications) R.string.setup_connected_example else R.string.connect_sample_prompt))
    }
}

internal fun toAskLabel(client: ConnectClient, getText: (Int) -> String): String = client.askLink?.label ?: getText(R.string.setup_ask_copy)

internal fun askInApp(context: Context, client: ConnectClient, prompt: String) {
    copy(context, context.getString(R.string.setup_ask_copy), prompt)
    client.askLink?.let { openUrl(context, it.toUrl(prompt)) }
}

@Composable
private fun AskButton(app: BrokerApp, client: ConnectClient, prompt: String, phone: PhoneToAsk) {
    val context = LocalContext.current
    if (phone == PhoneToAsk.NotIdentified) {
        Para(stringResource(R.string.agent_phones_not_identified))
        FilledButton(stringResource(KitR.string.common_try_again), { app.scope.launch { app.shell.agentPhones.check() } }, Modifier.fillMaxWidth())
        return
    }
    client.askLink?.let { Para(listOfNotNull(stringResource(R.string.setup_ask_copied), it.note).joinToString(" "), quiet = true) }
    val handOff = rememberHandOff { askInApp(context, client, prompt) }
    if (client.askLink != null) AskHandOffLine(handOff, client.agentName)
    val ask = if (client.askLink == null) { { askInApp(context, client, prompt) } } else handOff::start
    FilledButton(toAskLabel(client, context::getString), ask, Modifier.fillMaxWidth())
}
