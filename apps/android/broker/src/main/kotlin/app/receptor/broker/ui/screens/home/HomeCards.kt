package app.receptor.broker.ui.screens.home

import android.content.Context
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.abilities.Abilities
import app.receptor.broker.approval.Approvals
import app.receptor.broker.approval.MissedRequest
import app.receptor.broker.connection.ShellControl
import app.receptor.broker.modules.dismissModuleUpdates
import app.receptor.broker.notify.Notices
import app.receptor.broker.problems.ProblemWords
import app.receptor.broker.ui.*
import app.receptor.broker.ui.screens.abilities.toRequestTitle
import app.receptor.broker.ui.screens.activity.FixActions
import app.receptor.broker.ui.screens.agent.EndedAccess
import app.receptor.broker.ui.screens.connect.ReconnectFacts
import app.receptor.broker.ui.screens.connect.getReconnectFacts
import app.receptor.broker.ui.screens.connect.handleReconnect
import app.receptor.broker.ui.screens.module.ModuleUpdate
import app.receptor.broker.ui.screens.module.ModuleUpdateWords
import app.receptor.broker.ui.screens.module.findModuleUpdatesRoute
import app.receptor.broker.ui.screens.module.listModuleUpdates
import app.receptor.broker.ui.screens.setup.batteryFree
import app.receptor.broker.ui.screens.setup.notificationsOn
import app.receptor.uikit.R as KitR
import app.receptor.uikit.fingerprint.FingerprintProblem
import app.receptor.uikit.fingerprint.findFingerprintProblem
import app.receptor.uikit.page.BannerAction
import app.receptor.uikit.page.BannerTone
import receptor.core.activity.Fix
import receptor.core.activity.findAbilityFix
import receptor.core.auth.Connection
import receptor.core.connection.HomeLinkStatus
import receptor.core.connection.findLastUsedAt
import receptor.core.prefs.NoticeKind
import receptor.core.prefs.SetupStep
import receptor.core.setup.UnfinishedSetup

internal data class NeedsYou(
    val title: String,
    val text: String? = null,
    val tone: BannerTone = BannerTone.Ask,
    val actions: List<BannerAction>,
    val fix: Fix? = null,
    val need: Need = when {
        fix is Fix.Review -> Need.LIVE_REQUEST
        tone == BannerTone.Danger -> Need.BROKEN
        tone == BannerTone.Info -> Need.INFO
        else -> Need.ASK
    },
)

internal enum class Need { LIVE_REQUEST, REQUEST, BROKEN, SET_UP, RISK, ASK, INFO }

internal fun listByUrgency(cards: List<NeedsYou>): List<NeedsYou> = cards.sortedBy { it.need }

internal data class HomeNeeds(val shown: List<NeedsYou>, val risk: RiskCardContent?, val hidden: Int) {
    companion object {
        fun build(cards: List<NeedsYou>, risk: RiskCardContent?, showsAll: Boolean): HomeNeeds {
            val sorted = listByUrgency(cards)
            if (showsAll) return HomeNeeds(sorted, risk, hidden = 0)
            val first = sorted.firstOrNull()?.takeIf { risk == null || it.need < Need.RISK }
            val total = sorted.size + listOfNotNull(risk).size
            return HomeNeeds(listOfNotNull(first), risk.takeIf { first == null }, hidden = (total - 1).coerceAtLeast(0))
        }
    }
}

internal fun needsYou(
    app: BrokerApp, nav: Nav, fixes: FixActions, requestNotifications: () -> Unit, context: Context, s: ShellControl.Status, conns: List<Connection>, signedOutIds: Set<String>,
    unfinished: UnfinishedSetup?, link: HomeLinkStatus, abilitiesNeedingAccess: List<Abilities.Ability>,
    disconnect: (Connection) -> Unit,
): List<NeedsYou> {
    val out = mutableListOf<NeedsYou>()
    fun name(id: String) = conns.firstOrNull { it.id == id }?.name ?: context.getString(R.string.home_an_agent)
    val notices = app.notices.all().sortedByDescending { it.at }

    app.approvals.pending().firstOrNull()?.let { r ->
        val fix = Fix.Review(r.id)
        val cancel = BannerAction(context.getString(KitR.string.common_cancel)) { app.approvals.answer(r.id, Approvals.Reply(false)) }
        val actions = listOfNotNull(fixes.toBannerAction(fix, context), cancel.takeIf { r.kind == Approvals.Kind.SIGN_IN })
        out += NeedsYou(r.toWaitingTitle(context::getStringWithArgs), r.act, actions = actions, fix = fix)
    }
    app.sharedFiles.owner.listOpenRequests().mapTo(out) { request ->
        NeedsYou(
            context.getString(R.string.home_file_request, name(request.connectionId)), request.words.quoted,
            actions = listOf(BannerAction(context.getString(R.string.common_review)) { nav.push(Route.FileRequest(request.id)) }),
            need = Need.REQUEST,
        )
    }
    app.permissionRequests.listOpen().mapTo(out) { request ->
        NeedsYou(
            toRequestTitle(name(request.connectionId), request.abilities.mapNotNull { Abilities.find(it, app.features) }, context::getStringWithArgs), request.words.quoted,
            actions = listOf(BannerAction(context.getString(R.string.common_review)) { nav.push(Route.PermissionRequest(request.id)) }),
            need = Need.REQUEST,
        )
    }
    if (unfinished != null) findUnfinishedSetupCard(app, nav, context, unfinished)?.let(out::add)
    else if (!app.prefs.setupDone) {
        out += NeedsYou(context.getString(R.string.home_setup_finish), actions = listOf(BannerAction(context.getString(R.string.home_continue)) { nav.push(Route.Setup) }), need = Need.SET_UP)
    }
    notices.filter { it.kind == NoticeKind.Known.TRIED }.mapNotNullTo(out) { notice ->
        val agent = conns.firstOrNull { it.id == notice.connectionId } ?: return@mapNotNullTo null
        findTriedAbilityCard(app, fixes, context, agent, notice)
    }
    out += listConnectionNeedsYou(app, nav, context, s)
    app.listModuleUpdates().takeIf { it.isNotEmpty() }?.let { updates ->
        out += buildModuleUpdatesBanner(
            updates,
            review = { nav.push(findModuleUpdatesRoute(updates)) },
            dismiss = { app.dismissModuleUpdates(updates) },
            getText = context::getStringWithArgs,
        )
    }
    out += listProblemCards(app, nav, context)
    if (!notificationsOn(app) && conns.any { it.findLastUsedAt() != null }) {
        out += NeedsYou(context.getString(R.string.home_notifications_off), actions = listOf(BannerAction(context.getString(R.string.home_turn_on_notifications)) { requestNotifications() }))
    }
    if (findFingerprintProblem(context) == FingerprintProblem.NoneEnrolled) {
        out += NeedsYou(context.getString(R.string.home_add_fingerprint), actions = listOf(BannerAction(context.getString(KitR.string.common_open_security)) { openSecurity(context) }))
    }
    if (isBatteryCardDue(conns, link) && !batteryFree(app) && !app.prefs.isStepSkipped(SetupStep.BACKGROUND_CARD)) {
        out += buildBatteryCard(
            context::getString,
            allow = { openBatteryDialog(context) },
            notNow = {
                app.prefs.skipStep(SetupStep.BACKGROUND_CARD)
                app.changed()
            },
        )
    }
    conns.filter { it.id in signedOutIds }.forEach { conn ->
        out += buildSignedOutBanner(conn, nav, { getReconnectFacts(app) }, context::getStringWithArgs) { disconnect(conn) }
    }
    abilitiesNeedingAccess.forEach { a ->
        out += buildNeedsAccessCard(a.name, { nav.pushAndroidAccess(a.id) }, context::getStringWithArgs)
    }
    val missed = notices.filter { it.kind == NoticeKind.Known.MISSED }
    missed.firstOrNull()?.let { latest ->
        out += buildMissedRequestsBanner(
            MissedRequest(name(latest.connectionId), clock(context, latest.at), latest.subject),
            count = missed.size,
            dismissAll = { app.notices.dismiss(missed.map { it.key }.toSet()) },
            getText = context::getStringWithArgs,
        )
    }
    return listByUrgency(out)
}

private fun findTriedAbilityCard(app: BrokerApp, fixes: FixActions, context: Context, agent: Connection, notice: Notices.Notice): NeedsYou? {
    val ability = Abilities.find(notice.subject, app.features) ?: return null
    if (app.permissionRequests.isWaitingFor(agent.id, ability.id)) return null
    val choice = Abilities.toChoice(app.prefs, agent.id, ability.id)
    val fix = findAbilityFix(choice, ability.id, agent.id) ?: return null
    return NeedsYou(
        context.getString(R.string.common_agent_cant_use, agent.name, context.getString(ability.title)),
        text = fix.findWhereOffLine()?.let(context::getString),
        actions = listOf(
            fixes.toBannerAction(fix, context),
            BannerAction(context.getString(R.string.common_dismiss)) { app.notices.dismiss(notice.key) },
        ),
        fix = fix,
    )
}

private fun FixActions.toBannerAction(fix: Fix, context: Context): BannerAction =
    toAction(fix, context::getStringWithArgs).let { (label, run) -> BannerAction(label, run) }

internal fun Fix.AbilityOff.findWhereOffLine(): Int? = when (this) {
    is Fix.TurnOnPhoneAbility -> R.string.abilities_off_on_this_phone
    is Fix.TurnOnAgentAbility -> null
}

internal fun buildMissedRequestsBanner(latest: MissedRequest, count: Int, dismissAll: () -> Unit, getText: (Int, List<Any>) -> String): NeedsYou =
    NeedsYou(
        getText(toCountedStringId(R.string.common_missed_requests_one, R.string.common_missed_requests_other, count), listOf(count)),
        latest.toText(getText).let { text -> if (count == 1) text else getText(R.string.home_missed_most_recently, listOf(text)) },
        tone = BannerTone.Info,
        actions = listOf(BannerAction(getText(R.string.common_dismiss, emptyList()), dismissAll)),
    )

internal fun buildModuleUpdatesBanner(
    updates: List<ModuleUpdate>,
    review: () -> Unit,
    dismiss: () -> Unit,
    getText: (Int, List<Any>) -> String,
): NeedsYou {
    val words = ModuleUpdateWords.build(updates, getText)
    val reviewLabel = if (updates.size == 1) R.string.modules_review_changes else R.string.modules_review_updates
    return NeedsYou(
        words.title,
        words.text,
        actions = listOfNotNull(
            BannerAction(getText(reviewLabel, emptyList()), review),
            BannerAction(getText(R.string.common_dismiss, emptyList()), dismiss).takeIf { updates.all { it.isOff } },
        ),
    )
}

internal fun buildSignedOutBanner(
    conn: Connection,
    nav: Nav,
    getReconnectFacts: () -> ReconnectFacts,
    getText: (Int, List<Any>) -> String,
    disconnect: () -> Unit = {},
): NeedsYou {
    val words = ProblemWords.buildSignedOut(listOf(conn), getText)
    return NeedsYou(
        words.title,
        words.text,
        tone = BannerTone.Danger,
        actions = EndedAccess.toEndedAccess(conn).buildActions(
            renew = { handleReconnect(conn, nav, getReconnectFacts()) },
            disconnect = disconnect,
            getText = getText,
        ),
    )
}

internal fun isBatteryCardDue(connections: List<Connection>, link: HomeLinkStatus): Boolean =
    link is HomeLinkStatus.Down || connections.any { it.findLastUsedAt() != null }

internal fun buildBatteryCard(getText: (Int) -> String, allow: () -> Unit, notNow: () -> Unit) = NeedsYou(
    getText(R.string.home_keep_running),
    getText(R.string.home_keep_running_line),
    actions = listOf(BannerAction(getText(R.string.abilities_allow), allow), BannerAction(getText(R.string.common_not_now), notNow)),
)
