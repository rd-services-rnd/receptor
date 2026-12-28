package app.receptor.broker.ui.screens.home

import android.content.Context
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.connection.ShellControl
import app.receptor.broker.problems.ProblemWords
import app.receptor.broker.problems.StoppedConnection
import app.receptor.broker.problems.findStoppedConnection
import app.receptor.broker.ui.Nav
import app.receptor.broker.ui.Route
import app.receptor.broker.ui.getStringWithArgs
import app.receptor.broker.ui.screens.connect.buildTakenPortCards
import app.receptor.uikit.page.BannerAction
import app.receptor.uikit.page.BannerTone
import receptor.core.doctor.ShellCondition

internal fun listConnectionNeedsYou(app: BrokerApp, nav: Nav, context: Context, s: ShellControl.Status): List<NeedsYou> {
    val stopped = findStoppedConnectionToShow(s.condition, app.prefs.setupDone)?.let { stopped ->
        val restart = BannerAction(context.getString(R.string.home_restart)) { app.shell.restart() }
        val diagnose = BannerAction(context.getString(R.string.common_diagnostics)) { nav.push(Route.Diagnostics) }
        buildStoppedCard(stopped, context::getStringWithArgs, listOfNotNull(restart, diagnose.takeUnless { stopped.didStart }))
    }
    return listOfNotNull(stopped) + buildTakenPortCards(s.takenPorts, context::getStringWithArgs) { app.shell.restart() }
}

internal fun findStoppedConnectionToShow(condition: ShellCondition, isSetupDone: Boolean): StoppedConnection? =
    findStoppedConnection(condition)?.takeIf { isSetupDone || !it.didStart }

internal fun buildStoppedCard(stopped: StoppedConnection, getText: (Int, List<Any>) -> String, actions: List<BannerAction>): NeedsYou {
    val words = ProblemWords.buildStopped(stopped, getText)
    return NeedsYou(words.title, words.text, tone = BannerTone.Danger, actions = actions)
}
