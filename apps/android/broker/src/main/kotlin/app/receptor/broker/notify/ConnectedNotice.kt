package app.receptor.broker.notify

import android.app.Notification
import android.content.Context
import app.receptor.broker.BrokerApp
import app.receptor.broker.MainActivity
import app.receptor.broker.R
import app.receptor.broker.ui.screens.home.findUnfinishedSetup
import receptor.core.auth.Connection
import receptor.core.notifications.NotificationIds
import receptor.core.setup.UnfinishedSetup

class ConnectedNotice(private val app: BrokerApp) {
    @Volatile
    var isReceptorOpen = false

    @Volatile
    private var toldId: String? = null

    fun tell(collected: List<Connection>) {
        if (collected.isEmpty()) return
        val unfinished = findUnfinishedSetup(app, app.auth.connections(), app.shell.status().readyConnections)
        val agent = UnfinishedSetup.findToTell(collected, unfinished, isReceptorOpen)?.connection ?: return
        toldId = agent.id
        BrokerNotifications.showConnected(app, agent)
    }

    fun clearOnceUsed(connectionId: String) {
        if (connectionId != toldId) return
        toldId = null
        BrokerNotifications.clearConnected(app, connectionId)
    }
}

private fun BrokerNotifications.showConnected(context: Context, agent: Connection) {
    createChannels(context)
    val id = NotificationIds.agentConnected(agent.id)
    nm(context).notify(
        id,
        Notification.Builder(context, BrokerNotifications.REQUESTS)
            .setSmallIcon(R.drawable.ic_receptor)
            .setContentTitle(context.getString(R.string.connect_is_connected, agent.name))
            .setContentText(context.getString(R.string.notify_connected_text))
            .setCategory(Notification.CATEGORY_STATUS)
            .setAutoCancel(true)
            .setContentIntent(openApp(context, id, MainActivity.OPEN_FIRST_QUESTION))
            .build(),
    )
}

internal fun BrokerNotifications.clearConnected(context: Context, connectionId: String) = nm(context).cancel(NotificationIds.agentConnected(connectionId))
