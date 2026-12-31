package app.receptor.broker.notify

import android.app.Notification
import android.content.Context
import app.receptor.broker.BrokerApp
import app.receptor.broker.MainActivity
import app.receptor.broker.R
import receptor.core.auth.Connection
import receptor.core.notifications.NotificationIds
import receptor.core.remote.ConnectionRef

class ConnectedNotice(private val app: BrokerApp) {
    @Volatile
    var isReceptorOpen = false

    @Volatile
    private var toldId: String? = null

    fun record(ready: Set<ConnectionRef>) {
        val collected = app.auth.recordCollected(ready)
        collected.forEach(app.sharedFiles.owner::recordCollected)
        tell(collected)
    }

    private fun tell(collected: List<Connection>) {
        if (isReceptorOpen) return
        val place = app.prefs.findSetupPlace()
        val agent = place.findToTell(collected) ?: return
        toldId = agent.id
        BrokerNotifications.showConnected(app, agent, hasQuestion = place.finishing(agent).findQuestion(agent.id) != null)
    }

    fun clearOnceUsed(connectionId: String) {
        if (connectionId != toldId) return
        toldId = null
        BrokerNotifications.clearConnected(app, connectionId)
    }
}

private fun BrokerNotifications.showConnected(context: Context, agent: Connection, hasQuestion: Boolean) {
    createChannels(context)
    val id = NotificationIds.agentConnected(agent.id)
    nm(context).notify(
        id,
        Notification.Builder(context, BrokerNotifications.REQUESTS)
            .setSmallIcon(R.drawable.ic_receptor)
            .setContentTitle(context.getString(R.string.connect_is_connected, agent.name))
            .setContentText(if (hasQuestion) context.getString(R.string.notify_connected_text) else null)
            .setCategory(Notification.CATEGORY_STATUS)
            .setAutoCancel(true)
            .setContentIntent(openApp(context, id, MainActivity.OPEN_HOME))
            .build(),
    )
}

internal fun BrokerNotifications.clearConnected(context: Context, connectionId: String) = nm(context).cancel(NotificationIds.agentConnected(connectionId))
