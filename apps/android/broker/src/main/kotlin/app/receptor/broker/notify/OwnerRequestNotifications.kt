package app.receptor.broker.notify

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import app.receptor.broker.MainActivity
import app.receptor.broker.R
import receptor.core.approval.OwnerRequest

internal class OwnerRequestNotice(val notificationId: Int, val agentName: String, val text: String, val quotedWords: String, val launchExtra: String)

internal fun BrokerNotifications.showOwnerRequest(context: Context, request: OwnerRequest, notice: OwnerRequestNotice) {
    createChannels(context)
    val open = PendingIntent.getActivity(
        context, notice.notificationId,
        Intent(context, MainActivity::class.java).putExtra(notice.launchExtra, request.id)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
    nm(context).notify(notice.notificationId, Notification.Builder(context, BrokerNotifications.REQUESTS)
        .setSmallIcon(R.drawable.ic_receptor)
        .setContentTitle(notice.agentName)
        .setContentText(notice.text)
        .setStyle(Notification.BigTextStyle().bigText(notice.text + "\n" + notice.quotedWords))
        .setCategory(Notification.CATEGORY_REMINDER)
        .setTimeoutAfter(OwnerRequest.OPEN_MS)
        .setAutoCancel(true)
        .setContentIntent(open)
        .build())
}

internal fun BrokerNotifications.clearOwnerRequests(context: Context, connectionId: String) {
    clearFileRequest(context, connectionId)
    clearPermissionRequest(context, connectionId)
    clearConnected(context, connectionId)
}
