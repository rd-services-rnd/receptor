package app.receptor.broker.screen

import android.widget.Toast
import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import app.receptor.broker.agents.OwnerPermissions
import app.receptor.broker.notify.BrokerNotifications
import app.receptor.broker.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import receptor.core.modules.screen.ScreenCall
import receptor.core.modules.screen.ScreenRequest

internal class ActingPill(private val app: BrokerApp) {
    private val lock = Mutex()
    private var dismissal: Job? = null
    private var current: Registration? = null

    private class Registration(val connectionId: String)

    private fun findAgentName(connectionId: String) = ScreenRequest.ShowActing.findDisplayName(
        app.auth.connections().firstOrNull { it.id == connectionId }?.name,
    )

    suspend fun show(connectionId: String, pkg: String) = lock.withLock {
        if (OwnerPermissions.findAgent(app, connectionId)?.settings?.canAct != true || app.agentPauses.isPaused(connectionId)) return@withLock
        val name = findAgentName(connectionId)
        dismissal?.cancel()
        val registration = Registration(connectionId)
        current = registration
        app.moduleClient.call(ScreenCall.SHOW_ACTING, ScreenRequest.ShowActing(pkg, true, name)) {
            app.scope.launch { stop(connectionId) }
        }
        dismissal = app.scope.launch {
            delay(VISIBLE_MS)
            lock.withLock {
                if (current === registration) {
                    current = null
                    BrokerLog.catchAndRecordFailureRethrowingCancellation("Screen module acting indicator dismissal failed") {
                        app.moduleClient.call(ScreenCall.SHOW_ACTING, ScreenRequest.ShowActing(null, false))
                    }
                }
            }
        }
    }

    private suspend fun stop(connectionId: String) {
        lock.withLock {
            if (current?.connectionId == connectionId) {
                current = null
                dismissal?.cancel()
            }
        }
        val name = findAgentName(connectionId) ?: app.getString(R.string.approval_the_agent)
        if (!app.agentPauses.pause(connectionId)) return
        BrokerNotifications.showAgentPaused(app, connectionId, name)
        withContext(Dispatchers.Main) { Toast.makeText(app, app.getString(R.string.pill_paused, name), Toast.LENGTH_LONG).show() }
    }

    companion object {
        private const val VISIBLE_MS = 3_000L
    }
}
