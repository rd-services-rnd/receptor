package app.receptor.broker.ui.screens.setup

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import app.receptor.broker.BrokerApp
import app.receptor.broker.agents.OwnerPermissions
import app.receptor.broker.ui.Nav
import app.receptor.broker.ui.RepeatWhileResumed
import app.receptor.broker.ui.screens.connect.Connected
import app.receptor.broker.ui.screens.connect.FinishConnecting
import app.receptor.broker.ui.screens.connect.NotCollected
import app.receptor.uikit.sheet.rememberResumeCount
import receptor.core.agents.AdditionProgress
import receptor.core.connect.ConnectStep
import receptor.core.connect.SignInCollection
import receptor.core.connect.SignInPlace
import receptor.core.setup.SetupAttempt
import receptor.core.setup.SetupPlace
import receptor.core.setup.SetupSignIn

private const val COLLECTION_RECHECK_MS = 2_000L

@Composable
internal fun rememberSetupSignIn(app: BrokerApp, attempt: SetupAttempt, tick: Long): SetupSignIn? {
    val resumed = rememberResumeCount()
    var clock by remember { mutableIntStateOf(0) }
    val signIn = remember(app, attempt, tick, resumed, clock) { findSetupSignIn(app, attempt) }
    if (signIn?.collection == SignInCollection.WAITING) RepeatWhileResumed(COLLECTION_RECHECK_MS) { clock++ }
    return signIn
}

private fun findSetupSignIn(app: BrokerApp, attempt: SetupAttempt): SetupSignIn? {
    if (app.shell.agentPhones.progress == AdditionProgress.Working) return null
    val status = app.shell.status()
    val connections = app.auth.connections().filter { (it.signedInAt == null || app.auth.isSignedIn(it.id)) && OwnerPermissions.findAgent(app, it.id) != null }
    return SetupSignIn.find(attempt, connections, status.readyConnections, status.isLinkOnline, app.clock.now())
}

@Composable
internal fun FinishPage(attempt: SetupAttempt, signIn: SetupSignIn, onUp: (() -> Unit)?) =
    FinishConnecting(signIn.client.toAskedName(signIn.connection.name), signIn.findPlace(attempt), onUp)

@Composable
internal fun NotFinishedPage(app: BrokerApp, attempt: SetupAttempt, signIn: SetupSignIn, onUp: (() -> Unit)?, change: ((SetupPlace) -> SetupPlace) -> Unit) {
    fun again(place: SetupPlace) = place.reconnecting(signIn.connection, app.auth.connections(), app.clock.now())
    val useComputer = { change { again(it).connecting(ConnectStep.AddClient(signIn.client, isOnComputer = true)) } }
    NotCollected(signIn.connection.name, onUp, onTryAgain = { change(::again) }, useComputer.takeIf { signIn.findPlace(attempt) == SignInPlace.THIS_PHONE })
}

@Composable
internal fun ConnectedPage(app: BrokerApp, nav: Nav, signIn: SetupSignIn, tick: Long) =
    Connected(app, nav, signIn.connection, signIn.client, tick, isReported = signIn.collection == SignInCollection.COLLECTED, isInSetup = true)
