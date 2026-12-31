package app.receptor.broker

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.lifecycleScope
import app.receptor.broker.ui.App
import app.receptor.broker.ui.AskStepDown
import app.receptor.broker.ui.Nav
import app.receptor.broker.ui.BrokerTheme
import app.receptor.broker.ui.Route
import app.receptor.broker.ui.screens.setup.finishSetup
import receptor.core.setup.SetupLaunch
import app.receptor.broker.ui.screens.module.findModulesToCheckRoute
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import receptor.core.android.BrokerLaunchAction
import receptor.core.android.BrokerOpenInput
import receptor.core.gateway.GatewaySignIn

class MainActivity : androidx.activity.ComponentActivity() {
    internal val nav = Nav()
    private val tick = mutableLongStateOf(0L)
    private val stepDownId = mutableStateOf<String?>(null)
    private var watcher: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        BrokerService.start(this)
        val app = BrokerApp.of(this)
        val restored = nav.restoreState(savedInstanceState)
        when (SetupLaunch.decide(restored, app.prefs.setupDone, hasAgent = app.auth.connections().isNotEmpty())) {
            SetupLaunch.OPEN_SETUP -> nav.reset(Route.Setup)
            SetupLaunch.FINISH_SETUP -> {
                finishSetup(app)
                nav.reset(Route.Home)
            }
            SetupLaunch.KEEP_PAGE -> Unit
        }
        handle(intent, isRecreated = savedInstanceState != null)
        setContent {
            BrokerTheme {
                App(app, nav, tick.longValue)
                AskStepDown(app, stepDownId.value) { stepDownId.value = null }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        nav.saveState(outState)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handle(intent, isRecreated = false)
    }

    private fun handle(intent: Intent?, isRecreated: Boolean) {
        when (
            val action = BrokerLaunchAction.resolve(
                dataString = intent?.dataString,
                openExtra = intent?.getStringExtra(EXTRA_OPEN),
                stepDownExtra = intent?.getStringExtra(EXTRA_STEP_DOWN),
                fileRequestExtra = intent?.getStringExtra(BrokerLaunchAction.EXTRA_FILE_REQUEST),
                permissionRequestExtra = intent?.getStringExtra(BrokerLaunchAction.EXTRA_PERMISSION_REQUEST),
                isRecreated = isRecreated,
                isFromHistory = isFromRecents(intent),
            )
        ) {
            BrokerLaunchAction.Unchanged -> Unit
            is BrokerLaunchAction.AddRelay -> nav.pushOrReturnTo(Route.AddRelay(action.link))
            is BrokerLaunchAction.GatewayAddress -> {
                val app = BrokerApp.of(this)
                val shell = app.shell
                val destination = app.prefs.findSetupPlace().findSignInReturn()
                val link = GatewaySignIn.parseAppAddress(action.dataString)
                if (link == null) shell.refuseUnreadableGatewaySignInLink() else shell.finishGatewaySignIn(link)
                nav.returnFromSignIn(destination, isRefused = app.prefs.gatewaySignIn !is GatewaySignIn.Confirming)
            }
            is BrokerLaunchAction.StepDown -> {
                nav.pushOrReturnTo(Route.Connection(action.connectionId))
                stepDownId.value = action.connectionId
            }
            is BrokerLaunchAction.ReviewFileRequest -> nav.pushOrReturnTo(Route.FileRequest(action.requestId))
            is BrokerLaunchAction.ReviewPermissionRequest -> nav.pushOrReturnTo(Route.PermissionRequest(action.requestId))
            is BrokerLaunchAction.Open -> when (action.destination) {
                BrokerOpenInput.ACTIVITY -> nav.push(Route.Activity())
                BrokerOpenInput.CONNECTIONS -> nav.push(Route.Connections)
                BrokerOpenInput.UPDATES -> nav.push(Route.Updates)
                BrokerOpenInput.ADDRESS -> nav.pushAddress()
                BrokerOpenInput.MODULES -> nav.pushOrReturnTo(findModulesToCheckRoute(BrokerApp.of(this)))
                BrokerOpenInput.HOME -> nav.openHomeUnlessInSetup()
                BrokerOpenInput.FIRST_QUESTION -> nav.openFirstQuestion()
                BrokerOpenInput.UNCHANGED -> Unit
            }
        }
    }

    private fun isFromRecents(intent: Intent?): Boolean = (intent?.flags ?: 0) and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0

    override fun onResume() {
        super.onResume()
        val app = BrokerApp.of(this)
        app.onActivityResumed()
        app.connectedNotice.isReceptorOpen = true
        app.onOwnerOpened()
        app.shell.report()
        watcher = lifecycleScope.launch { app.changes.collectLatest { tick.longValue = it } }
    }

    override fun onPause() {
        BrokerApp.of(this).run {
            connectedNotice.isReceptorOpen = false
            onActivityPaused()
        }
        watcher?.cancel()
        super.onPause()
    }

    companion object {
        const val EXTRA_OPEN = BrokerOpenInput.EXTRA_OPEN
        const val EXTRA_STEP_DOWN = BrokerLaunchAction.EXTRA_STEP_DOWN
        const val OPEN_ACTIVITY = BrokerOpenInput.OPEN_ACTIVITY
        const val OPEN_CONNECTIONS = BrokerOpenInput.OPEN_CONNECTIONS
        const val OPEN_UPDATES = BrokerOpenInput.OPEN_UPDATES
        const val OPEN_ADDRESS = BrokerOpenInput.OPEN_ADDRESS
        const val OPEN_MODULES = BrokerOpenInput.OPEN_MODULES
        const val OPEN_HOME = BrokerOpenInput.OPEN_HOME
        const val OPEN_FIRST_QUESTION = BrokerOpenInput.OPEN_FIRST_QUESTION
    }
}
