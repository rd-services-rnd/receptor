package app.receptor.broker.ui.screens.setup

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import app.receptor.broker.BrokerApp
import app.receptor.broker.ui.LocalIsPreviewBeneath
import app.receptor.broker.ui.Nav
import app.receptor.broker.ui.Route
import receptor.core.connect.ConnectClient
import receptor.core.connect.ConnectFlow
import receptor.core.connect.ConnectStep
import receptor.core.connect.FirstQuestion
import receptor.core.setup.SetupPage
import receptor.core.setup.SetupPlace

@Composable
fun SetupScreen(app: BrokerApp, nav: Nav, tick: Long) {
    var place by remember(tick) { mutableStateOf(app.prefs.findSetupPlace()) }
    val isSignedIn = remember(tick) { hasSignedIn(app) }
    var isSeeingEverything by rememberSaveable { mutableStateOf(false) }
    var isAskingWhere by rememberSaveable { mutableStateOf(false) }
    val pages = rememberSaveableStateHolder()
    val page = SetupPage.decide(place.attempt, isSignedIn).let { if (it == SetupPage.CONNECT) SetupPage.CHOOSE_APP else it }

    fun change(to: (SetupPlace) -> SetupPlace) {
        app.prefs.changeSetupPlace(to)
        place = app.prefs.findSetupPlace()
    }

    val previous: (() -> Unit)? = when {
        isAskingWhere -> ({ isAskingWhere = false })
        isSeeingEverything -> ({ isSeeingEverything = false })
        page == SetupPage.QUESTION -> null
        else -> ({
            isAskingWhere = page == SetupPage.SIGN_IN && place.client?.appHost == null
            change { it.goingBack(page) }
        })
    }
    val up = previous ?: if (app.prefs.setupDone) ({ nav.pop(); Unit }) else null
    BackHandler(enabled = !LocalIsPreviewBeneath.current && previous != null) { up?.invoke() }

    fun ask(question: FirstQuestion) {
        isSeeingEverything = false
        change { it.goingBack(SetupPage.QUESTION).asking(question) }
    }

    fun choose(client: ConnectClient) {
        isAskingWhere = false
        change { it.goingBack(SetupPage.SIGN_IN).choosing(client) }
        if (hasSignedIn(app)) leaveSetup(app, nav, ConnectFlow.toNextStep(client, hasAddress = true, isReconnect = false))
    }

    pages.SaveableStateProvider(if (isSeeingEverything) EVERYTHING_KEY else page.name) {
        when {
            isSeeingEverything -> EverythingItCanDoPage(app, tick, up) { ask(FirstQuestion.HELP_ME_CHOOSE) }
            page == SetupPage.QUESTION -> QuestionPage(
                app, tick, up, onAsk = ::ask,
                onSeeEverything = { isSeeingEverything = true },
                onSignIn = if (isSignedIn) null else ({ leaveSetup(app, nav, ConnectStep.Choose) }),
            )
            page == SetupPage.CHOOSE_APP -> WhichAppPage(up, onChoose = ::choose) { isAskingWhere = true }
            else -> place.client?.let { SignInPage(app, nav, it, up) }
        }
    }
    if (isAskingWhere) WhereItRunsSheet({ isAskingWhere = false }, onChoose = ::choose) { leaveSetup(app, nav, ConnectStep.LocalAddress) }
}

private const val EVERYTHING_KEY = "everything"

private fun hasSignedIn(app: BrokerApp): Boolean = app.shell.findPublicAddress() != null && app.prefs.hasAcceptedTerms

internal fun leaveSetup(app: BrokerApp, nav: Nav, step: ConnectStep) {
    if (app.prefs.hasAcceptedTerms) finishSetup(app)
    nav.push(Route.Connect(step))
}

internal fun finishSetup(app: BrokerApp) {
    if (app.prefs.setupDone) return
    app.prefs.setupDone = true
    app.onOwnerOpened()
    app.shell.start()
    app.changed()
}
