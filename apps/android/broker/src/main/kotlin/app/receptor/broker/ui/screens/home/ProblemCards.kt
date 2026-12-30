package app.receptor.broker.ui.screens.home

import app.receptor.broker.problems.findLogAlteration
import android.app.NotificationManager
import android.content.Context
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.modules.ModuleOffWithOther
import app.receptor.broker.modules.listModulesReadyToReturn
import app.receptor.broker.notify.BrokerNotifications
import app.receptor.broker.notify.UsagePause
import app.receptor.broker.problems.ProblemWords
import app.receptor.broker.problems.findCurrentUsagePause
import app.receptor.broker.problems.listBlockedModules
import app.receptor.broker.problems.toProblem
import app.receptor.broker.ui.Nav
import app.receptor.broker.ui.Route
import app.receptor.broker.ui.getStringWithArgs
import app.receptor.broker.ui.openRequestChannelSettings
import app.receptor.uikit.page.BannerAction
import app.receptor.uikit.page.BannerTone
import receptor.core.problems.OwnerProblem

internal fun listProblemCards(app: BrokerApp, nav: Nav, context: Context): List<NeedsYou> {
    val getText = context::getStringWithArgs
    fun <T> T.unlessDismissed(problem: OwnerProblem): T? = takeUnless { app.problems.isDismissed(problem) }
    return buildList {
        app.listBlockedModules().forEach { row -> add(buildModuleBlockedCard(row.label, { nav.push(Route.Module(row.packageName)) }, getText)) }
        listModulesReadyToReturn(app.modules.listInstalled(), app.notices.listModulesOffWithOther()).forEach { off ->
            val packageName = off.module.candidate.packageName
            add(buildModuleOffWithOtherCard(off, { nav.push(Route.Module(packageName)) }, { app.notices.dismissModuleOffWithOther(packageName) }, getText))
        }
        findLogAlteration(app)?.let { it.unlessDismissed(it.toProblem()) }?.let { alteration ->
            add(buildActivityChangedCard({ nav.push(Route.Activity()) }, { app.problems.dismiss(alteration.toProblem()) }, getText))
        }
        app.findCurrentUsagePause()?.let { it.unlessDismissed(it.toProblem()) }?.let { pause ->
            add(buildUsageLimitCard(pause, { app.problems.dismiss(pause.toProblem()) }, getText))
        }
        if (BrokerNotifications.isRequestChannelOff(app.getSystemService(NotificationManager::class.java))) {
            add(buildRequestChannelCard({ openRequestChannelSettings(context) }, getText))
        }
    }
}

internal fun buildNeedsAccessCard(ability: String, allow: () -> Unit, getText: (Int, List<Any>) -> String): NeedsYou {
    val words = ProblemWords.buildNeedsAccess(listOf(ability), getText)
    return NeedsYou(words.title, words.text, actions = listOf(BannerAction(getText(R.string.abilities_allow, emptyList()), allow)))
}

internal fun buildModuleBlockedCard(label: String, review: () -> Unit, getText: (Int, List<Any>) -> String): NeedsYou {
    val words = ProblemWords.buildModuleBlocked(listOf(label), getText)
    return NeedsYou(words.title, words.text, tone = BannerTone.Danger, actions = listOf(BannerAction(getText(R.string.common_review, emptyList()), review)))
}

internal fun buildModuleOffWithOtherCard(off: ModuleOffWithOther, review: () -> Unit, dismiss: () -> Unit, getText: (Int, List<Any>) -> String): NeedsYou = NeedsYou(
    getText(R.string.home_module_still_off_title, listOf(off.module.candidate.pkg.label)),
    getText(R.string.home_module_still_off_text, listOf(off.other.candidate.pkg.label)),
    actions = listOf(
        BannerAction(getText(R.string.common_review, emptyList()), review),
        BannerAction(getText(R.string.common_dismiss, emptyList()), dismiss),
    ),
)

internal fun buildActivityChangedCard(open: () -> Unit, dismiss: () -> Unit, getText: (Int, List<Any>) -> String): NeedsYou {
    val words = ProblemWords.buildActivityChanged(getText)
    return NeedsYou(
        words.title,
        words.text,
        tone = BannerTone.Danger,
        actions = listOf(
            BannerAction(getText(R.string.home_open_activity, emptyList()), open),
            BannerAction(getText(R.string.common_dismiss, emptyList()), dismiss),
        ),
    )
}

internal fun buildUsageLimitCard(pause: UsagePause, dismiss: () -> Unit, getText: (Int, List<Any>) -> String): NeedsYou =
    NeedsYou(pause.notice.title, pause.notice.body, actions = listOf(BannerAction(getText(R.string.common_dismiss, emptyList()), dismiss)))

internal fun buildRequestChannelCard(fix: () -> Unit, getText: (Int, List<Any>) -> String): NeedsYou =
    NeedsYou(getText(R.string.home_request_notifications_off, emptyList()), actions = listOf(BannerAction(getText(R.string.home_turn_on_notifications, emptyList()), fix)))
