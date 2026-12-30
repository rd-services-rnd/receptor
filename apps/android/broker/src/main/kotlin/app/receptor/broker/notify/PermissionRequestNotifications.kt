package app.receptor.broker.notify

import android.content.Context
import app.receptor.broker.R
import receptor.core.abilities.PermissionRequest
import receptor.core.android.BrokerLaunchAction
import receptor.core.notifications.NotificationIds
import receptor.core.toAndList

internal fun BrokerNotifications.showPermissionRequest(context: Context, request: PermissionRequest, agentName: String, titles: List<String>) = showOwnerRequest(
    context, request,
    OwnerRequestNotice(
        NotificationIds.permissionRequest(request.connectionId), agentName, context.getString(R.string.notify_permission_request_text, titles.toAndList()),
        request.words.quoted, BrokerLaunchAction.EXTRA_PERMISSION_REQUEST,
    ),
)

internal fun BrokerNotifications.clearPermissionRequest(context: Context, connectionId: String) =
    nm(context).cancel(NotificationIds.permissionRequest(connectionId))
