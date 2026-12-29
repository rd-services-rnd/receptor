package app.receptor.broker.notify

import android.content.Context
import app.receptor.broker.R
import app.receptor.broker.abilities.Abilities
import app.receptor.broker.ui.getStringWithArgs
import receptor.core.abilities.AbilityId
import receptor.core.abilities.PermissionRequest
import receptor.core.android.BrokerLaunchAction
import receptor.core.notifications.NotificationIds
import receptor.core.toAndList

internal fun BrokerNotifications.showPermissionRequest(context: Context, request: PermissionRequest, agentName: String, abilities: List<Abilities.Ability>) = showOwnerRequest(
    context, request,
    OwnerRequestNotice(
        NotificationIds.permissionRequest(request.connectionId), agentName, toWantedText(abilities, context::getStringWithArgs),
        request.words.quoted, BrokerLaunchAction.EXTRA_PERMISSION_REQUEST,
    ),
)

internal fun BrokerNotifications.clearPermissionRequest(context: Context, connectionId: String) =
    nm(context).cancel(NotificationIds.permissionRequest(connectionId))

internal fun toWantedText(abilities: List<Abilities.Ability>, getText: (Int, List<Any>) -> String): String =
    if (abilities.singleOrNull()?.id == AbilityId.USAGE) getText(R.string.notify_permission_request_usage, emptyList())
    else getText(R.string.notify_permission_request_text, listOf(abilities.map { getText(it.title, emptyList()) }.toAndList()))
