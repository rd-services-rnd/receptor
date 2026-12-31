package app.receptor.broker.ui.screens.setup

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.ui.LocalIsPreviewBeneath
import app.receptor.broker.ui.Nav
import app.receptor.broker.ui.PageStack
import app.receptor.broker.ui.Route
import app.receptor.broker.ui.screens.SetupConsent
import app.receptor.broker.ui.screens.connect.AddClientScreen
import app.receptor.broker.ui.screens.connect.AskedQuestion
import app.receptor.broker.ui.screens.connect.ConnectMoves
import app.receptor.broker.ui.screens.connect.HoldPairingWindow
import app.receptor.broker.ui.screens.connect.OtherWayScreen
import app.receptor.broker.ui.screens.connect.QuestionAccess
import app.receptor.broker.ui.screens.connect.ShowWaitingSignIn
import app.receptor.broker.ui.screens.connect.TurnOnNotifications
import app.receptor.broker.ui.screens.connect.isNotificationPageDue
import app.receptor.broker.ui.screens.connect.rememberAskedQuestion
import app.receptor.uikit.page.BarAction
import app.receptor.uikit.page.LocalPageAction
import app.receptor.uikit.sheet.rememberResumeCount
import receptor.core.connect.ConnectClient
import receptor.core.connect.ConnectStep
import receptor.core.connect.QuestionStep
import receptor.core.setup.SetupAttempt
import receptor.core.setup.SetupFacts
import receptor.core.setup.SetupPage
import receptor.core.setup.SetupPlace

private class SetupStop(val index: Int, val facts: SetupFacts, val isSeeingEverything: Boolean = false) {
    val key: String get() = if (isSeeingEverything) "everything" else "$index.${facts.page}"
}

@Composable
fun SetupScreen(app: BrokerApp, nav: Nav, tick: Long) {
    var place by remember(tick) { mutableStateOf(app.prefs.findSetupPlace()) }
    var isSeeingEverything by rememberSaveable { mutableStateOf(false) }
    val asked = rememberAskedQuestion(app, tick)
    val facts = findSetupFacts(app, place, asked, tick)
    val saved = rememberSaveableStateHolder()

    fun change(to: (SetupPlace) -> SetupPlace) {
        app.prefs.changeSetupPlace(to)
        place = app.prefs.findSetupPlace()
        app.changed()
    }

    if (facts.isAwaitingSignIn || facts.signIn != null) HoldPairingWindow(app, facts.attempt.toConnectStep(), isConnected = facts.signIn != null)
    val stops = facts.stops.mapIndexed(::SetupStop)
    val pages = if (isSeeingEverything) stops + SetupStop(stops.size, facts, isSeeingEverything = true) else stops
    val goBack: () -> Unit = {
        if (isSeeingEverything) isSeeingEverything = false
        else facts.goBack()?.let { earlier -> change { it.showing(earlier) } }
    }
    val leave = if (canLeaveSetup(app)) ({ closeSetup(app, nav) }) else null
    val finishLater = {
        change(SetupPlace::puttingOff)
        nav.reset(Route.Home)
    }
    PageStack(
        pages, SetupStop::key, saved,
        canGoBack = !LocalIsPreviewBeneath.current && pages.size > 1,
        onBack = goBack,
        isFading = { from, to -> to.index < from.index },
    ) { stop ->
        val up = if (stop.index == 0) leave else goBack
        ShowWaitingSignIn(app, tick, facts.attempt::isAskedBy) {
            if (stop.isSeeingEverything) EverythingItCanDoPage(app, tick, goBack)
            else OfferFinishLater(finishLater.takeIf { stop.facts.canFinishLater }) {
                SetupStopPage(app, nav, stop.facts, asked, tick, up, { isSeeingEverything = true }, ::change)
            }
        }
    }
}

@Composable
internal fun OfferFinishLater(onFinishLater: (() -> Unit)?, content: @Composable () -> Unit) {
    val action = onFinishLater?.let { BarAction(label = stringResource(R.string.setup_finish_later), onClick = it) }
    CompositionLocalProvider(LocalPageAction provides action, content = content)
}

@Composable
private fun findSetupFacts(app: BrokerApp, place: SetupPlace, asked: AskedQuestion, tick: Long): SetupFacts {
    val resumed = rememberResumeCount()
    val attempt = place.attempt ?: SetupAttempt()
    return SetupFacts(
        attempt = attempt,
        link = remember(tick, resumed, place) { findPhoneLink(app) },
        needsTerms = remember(tick, place) { !app.prefs.hasAcceptedTerms },
        isPaused = remember(tick, resumed) { app.access.isPaused() },
        needsAccess = asked.step != QuestionStep.READY,
        areNoticesUndecided = remember(tick, resumed, place) { isNotificationPageDue(app) },
        signIn = rememberSetupSignIn(app, attempt, tick),
    )
}

@Composable
internal fun SetupStopPage(
    app: BrokerApp, nav: Nav, facts: SetupFacts, asked: AskedQuestion, tick: Long,
    onUp: (() -> Unit)?, onSeeEverything: () -> Unit, change: ((SetupPlace) -> SetupPlace) -> Unit,
) {
    val attempt = facts.attempt
    val client = attempt.client ?: ConnectClient.OTHER
    val up = onUp ?: {}
    val goBy: (ConnectStep) -> Unit = { way ->
        app.shell.dropUnfinishedLink()
        if (!facts.needsTerms) startServer(app)
        change { it.goingBy(way) }
    }
    when (facts.page) {
        SetupPage.QUESTION -> QuestionPage(
            app, tick, onUp, attempt.shownQuestion,
            onAsk = { question -> change { it.asking(question) } },
            onSeeEverything = onSeeEverything,
            onSignIn = if (facts.isSignedIn) null else ({ shown -> change { it.signingInFirst(shown) } }),
        )
        SetupPage.CHOOSE_APP -> WhichAppPage(onUp, onThisPhone = { goBy(ConnectStep.LocalAddress) }) { chosen ->
            if (facts.isSignedIn) startServer(app)
            change { it.choosing(chosen) }
        }
        SetupPage.TERMS -> SetupConsent(isWithoutAccount = true, onUp) {
            app.prefs.acceptTerms()
            startServer(app)
            app.changed()
        }
        SetupPage.OTHER_WAYS, SetupPage.OTHER_WAY -> OtherWayScreen(
            app, nav, attempt.otherWay ?: ConnectStep.OtherWays, signedIn = null, tick, needsWebAddress = client.appHost != null, onUp = up, onOpen = goBy,
        )
        SetupPage.PAUSED -> PausedPage(onUp, app::resume)
        SetupPage.SIGN_IN -> SignInPage(app, client, onUp) { goBy(ConnectStep.OtherWays) }
        SetupPage.LINK -> LinkPage(app, tick, onUp)
        SetupPage.GIVE_ACCESS -> QuestionAccess(app, tick, asked, up) { question -> change { it.asking(question) } }
        SetupPage.OFFER_NOTICES -> TurnOnNotifications(app, client, up)
        SetupPage.CONNECT -> {
            val moves = ConnectMoves(
                agentName = client.toAskedName(attempt.findReconnected(app.auth.connections())?.name.orEmpty()),
                onUp = up,
                onChange = { step -> change { it.connecting(step) } },
                onChangeApp = if (attempt.isReconnecting) null else ({ change { it.showing(attempt.withoutApp()) } }),
                onManageAddress = if (attempt.isFirstSetUp) null else nav::pushAddress,
            )
            AddClientScreen(app, nav, attempt.toConnectStep(client), tick, moves)
        }
        SetupPage.FINISH -> facts.signIn?.let { FinishPage(attempt, it, onUp) }
        SetupPage.NOT_FINISHED -> facts.signIn?.let { NotFinishedPage(app, attempt, it, onUp, change) }
        SetupPage.CONNECTED -> facts.signIn?.let { ConnectedPage(app, nav, it, tick) }
    }
}
