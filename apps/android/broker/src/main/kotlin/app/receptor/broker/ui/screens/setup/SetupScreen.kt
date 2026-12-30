package app.receptor.broker.ui.screens.setup

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import app.receptor.broker.ui.LocalIsPreviewBeneath
import app.receptor.broker.ui.Nav
import app.receptor.broker.ui.Route
import receptor.core.connect.ConnectClient
import receptor.core.connect.ConnectFlow
import receptor.core.connect.ConnectStep
import receptor.core.connect.FirstQuestion
import receptor.core.setup.SetupPlace

private val placeSaver = Saver<SetupPlace, String>(save = { it.toJson() }, restore = { SetupPlace.parse(it, BrokerLog::recordFailure) })

@Composable
fun SetupScreen(app: BrokerApp, nav: Nav, tick: Long) {
    var place by rememberSaveable(stateSaver = placeSaver) { mutableStateOf(SetupPlace.resume(app.prefs.firstQuestion, app.prefs.connectingClient)) }
    val pages = rememberSaveableStateHolder()
    val previous = place.previous()
    val up: (() -> Unit)? = when {
        previous != null -> ({ place = previous })
        app.prefs.setupDone -> ({ nav.pop() })
        else -> null
    }
    BackHandler(enabled = !LocalIsPreviewBeneath.current && previous != null) { up?.invoke() }

    fun ask(question: FirstQuestion) {
        app.prefs.firstQuestion = question
        place = SetupPlace.WhichApp
    }

    fun choose(client: ConnectClient) {
        val hasAddress = app.shell.findPublicAddress() != null
        app.prefs.signInReturn = ConnectStep.SetUpAddress(client)
        if (hasAddress && app.prefs.hasAcceptedTerms) leaveSetup(app, nav, ConnectFlow.toNextStep(client, hasAddress = true, isReconnect = false))
        else place = SetupPlace.SignIn(client)
    }

    val isAskingWhere = place == SetupPlace.WhereItRuns
    val page = if (isAskingWhere) SetupPlace.WhichApp else place
    pages.SaveableStateProvider(page.toJson()) {
        when (page) {
            SetupPlace.Question -> QuestionPage(
                app, tick, up, onAsk = ::ask,
                onSeeEverything = { place = SetupPlace.EverythingItCanDo },
                onSignIn = {
                    app.prefs.firstQuestion = null
                    leaveSetup(app, nav, ConnectStep.Choose)
                },
            )
            SetupPlace.EverythingItCanDo -> EverythingItCanDoPage(app, tick, up) { ask(FirstQuestion.HELP_ME_CHOOSE) }
            SetupPlace.WhichApp, SetupPlace.WhereItRuns -> WhichAppPage(up, onChoose = ::choose) { place = SetupPlace.WhereItRuns }
            is SetupPlace.SignIn -> SignInPage(app, nav, page.client, up)
        }
    }
    if (isAskingWhere) WhereItRunsSheet({ place = SetupPlace.WhichApp }, onChoose = ::choose) { leaveSetup(app, nav, ConnectStep.LocalAddress) }
}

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
