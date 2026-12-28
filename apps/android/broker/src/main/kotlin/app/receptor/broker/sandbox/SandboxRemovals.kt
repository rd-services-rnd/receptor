package app.receptor.broker.sandbox

import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import receptor.core.wire.Peer
import receptor.core.wire.PeerApp

object SandboxRemovals {
    private const val PACKAGE_SCHEME = "package"
    private const val NO_UID = -1

    fun watch(app: BrokerApp) {
        val filter = IntentFilter(Intent.ACTION_PACKAGE_REMOVED).apply { addDataScheme(PACKAGE_SCHEME) }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = handleRemoved(app, intent)
        }
        app.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
    }

    private fun handleRemoved(app: BrokerApp, intent: Intent) {
        val peer = Peer.findSandbox(intent.data?.schemeSpecificPart, intent.getIntExtra(Intent.EXTRA_UID, NO_UID)) ?: return
        val isUpdate = intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)
        (peer.app as? PeerApp.Sandbox)?.let { app.codeSandboxes.closeSlot(it.slot) }
        onRemoved(
            isUpdate = isUpdate,
            deleteGrants = { app.callGrants.deleteBoundTo(peer) },
            endJobs = { app.sessions.endJobsOf(peer) },
            removeAssignment = { (peer.app as? PeerApp.Sandbox)?.let { app.sandboxes.onRemoved(it.slot, peer.uid) } },
            recordEvent = BrokerLog::recordEvent,
            onChanged = app::changed,
        )
    }

    internal fun onRemoved(
        isUpdate: Boolean,
        deleteGrants: () -> Unit,
        endJobs: () -> Unit,
        removeAssignment: () -> Unit,
        recordEvent: (String) -> Unit,
        onChanged: () -> Unit,
    ) {
        deleteGrants()
        endJobs()
        if (!isUpdate) removeAssignment()
        recordEvent(if (isUpdate) "Sandbox updated and its grants and jobs ended" else "Sandbox removed and its assignment ended")
        onChanged()
    }
}
