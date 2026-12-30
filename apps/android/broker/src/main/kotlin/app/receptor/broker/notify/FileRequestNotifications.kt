package app.receptor.broker.notify

import android.content.Context
import app.receptor.broker.R
import receptor.core.android.BrokerLaunchAction
import receptor.core.notifications.NotificationIds
import receptor.core.shared.FileRequest

internal fun BrokerNotifications.showFileRequest(context: Context, request: FileRequest, agentName: String) = showOwnerRequest(
    context, request,
    OwnerRequestNotice(
        NotificationIds.fileRequest(request.connectionId), agentName, context.getString(R.string.notify_file_request_text),
        request.words.quoted, BrokerLaunchAction.EXTRA_FILE_REQUEST,
    ),
)

internal fun BrokerNotifications.clearFileRequest(context: Context, connectionId: String) =
    nm(context).cancel(NotificationIds.fileRequest(connectionId))
