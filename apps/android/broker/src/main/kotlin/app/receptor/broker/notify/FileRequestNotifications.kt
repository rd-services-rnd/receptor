package app.receptor.broker.notify

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import app.receptor.broker.MainActivity
import app.receptor.broker.R
import receptor.core.android.BrokerLaunchAction
import receptor.core.notifications.NotificationIds
import receptor.core.shared.FileRequest

internal fun BrokerNotifications.showFileRequest(context: Context, request: FileRequest, agentName: String) {
    createChannels(context)
    val text = context.getString(R.string.notify_file_request_text)
    val id = NotificationIds.fileRequest(request.connectionId)
    val open = PendingIntent.getActivity(
        context, id,
        Intent(context, MainActivity::class.java).putExtra(BrokerLaunchAction.EXTRA_FILE_REQUEST, request.id)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
    nm(context).notify(id, Notification.Builder(context, BrokerNotifications.REQUESTS)
        .setSmallIcon(R.drawable.ic_receptor)
        .setContentTitle(agentName)
        .setContentText(text)
        .setStyle(Notification.BigTextStyle().bigText(text + "\n" + request.words.quoted))
        .setCategory(Notification.CATEGORY_REMINDER)
        .setTimeoutAfter(FileRequest.OPEN_MS)
        .setAutoCancel(true)
        .setContentIntent(open)
        .build())
}

internal fun BrokerNotifications.clearFileRequest(context: Context, connectionId: String) =
    nm(context).cancel(NotificationIds.fileRequest(connectionId))
