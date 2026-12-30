package app.receptor.broker.notify

import app.receptor.broker.ApprovalActivity
import app.receptor.broker.approval.Approvals
import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerService
import app.receptor.broker.MainActivity
import app.receptor.broker.approval.MissedRequest
import app.receptor.broker.R
import app.receptor.broker.RequestReceiver
import app.receptor.broker.activity.ActivityFeed
import app.receptor.broker.agents.OwnerPermissions
import app.receptor.broker.approval.ApprovalFlows
import app.receptor.broker.problems.ProblemWords
import app.receptor.broker.ui.toCountedStringId
import app.receptor.broker.ui.getStringWithArgs
import app.receptor.broker.ui.clock
import app.receptor.broker.ui.date
import app.receptor.broker.ui.screens.module.ModuleUpdate
import app.receptor.broker.ui.screens.module.ModuleUpdateWords
import receptor.core.android.BrokerServiceInput
import receptor.core.cli.Outbound
import receptor.core.notifications.NotificationIds
import receptor.core.notifications.UnlockNotice
import receptor.core.notifications.WideAccess
import receptor.core.policy.AgentMode
import receptor.core.policy.ModeText
import receptor.core.problems.ProblemConcern
import androidx.annotation.StringRes
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import java.text.DateFormat
import java.util.Date

private fun Notification.Builder.quiet(): Notification.Builder =
    setOnlyAlertOnce(true).setGroupAlertBehavior(Notification.GROUP_ALERT_SUMMARY)

object BrokerNotifications {
    const val REQUESTS = "requests"
    const val STATUS = "status"
    const val REMINDERS = "reminders"
    const val AGENT_MESSAGES = "agent_messages"
    const val ACCESS_REMINDERS = "access_reminders"
    const val STATUS_ID = 1

    fun showCamera(context: Context, agent: String, front: Boolean) {
        createChannels(context)
        val title = context.getString(if (front) R.string.camera_front else R.string.camera_back, agent)
        nm(context).notify(NotificationIds.CAMERA, Notification.Builder(context, STATUS)
            .setSmallIcon(R.drawable.ic_receptor)
            .setContentTitle(title)
            .setOngoing(true)
            .quiet()
            .build())
    }

    fun clearCamera(context: Context) = nm(context).cancel(NotificationIds.CAMERA)

    fun showUnlockRequest(context: Context, who: String) {
        createChannels(context)
        val open = PendingIntent.getActivity(context, NotificationIds.UNLOCK, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notice = UnlockNotice.build(who)
        val notification = Notification.Builder(context, REQUESTS)
            .setSmallIcon(R.drawable.ic_receptor)
            .setContentTitle(notice.title)
            .setContentText(notice.text)
            .setCategory(Notification.CATEGORY_REMINDER)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setTimeoutAfter(UnlockNotice.WAIT_MS)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        nm(context).notify(NotificationIds.UNLOCK, notification)
    }

    fun clearUnlockRequest(context: Context) = nm(context).cancel(NotificationIds.UNLOCK)

    fun showAgentPaused(context: Context, connectionId: String, name: String) {
        createChannels(context)
        nm(context).notify(NotificationIds.agentPaused(connectionId), buildAgentPaused(context, connectionId, name))
    }

    internal fun buildAgentPaused(context: Context, connectionId: String, name: String): Notification =
        Notification.Builder(context, REMINDERS)
            .setSmallIcon(R.drawable.ic_receptor)
            .setContentTitle(context.getString(R.string.notify_agent_paused_title, name))
            .setContentText(context.getString(R.string.notify_agent_paused_text))
            .setContentIntent(openApp(context, NotificationIds.agentPaused(connectionId), MainActivity.OPEN_CONNECTIONS))
            .setOnlyAlertOnce(true)
            .build()

    fun clearAgentPaused(context: Context, connectionId: String) = nm(context).cancel(NotificationIds.agentPaused(connectionId))

    internal fun showModuleUpdates(context: Context, updates: List<ModuleUpdate>) {
        val words = ModuleUpdateWords.build(updates, context::getStringWithArgs)
        createChannels(context)
        nm(context).notify(NotificationIds.MODULE_UPDATES, Notification.Builder(context, REMINDERS)
            .setSmallIcon(R.drawable.ic_receptor)
            .setContentTitle(words.title)
            .setContentText(words.text)
            .setStyle(Notification.BigTextStyle().bigText(words.text))
            .setContentIntent(openApp(context, NotificationIds.MODULE_UPDATES, MainActivity.OPEN_MODULES))
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .build())
    }

    fun clearModuleUpdates(context: Context) = nm(context).cancel(NotificationIds.MODULE_UPDATES)

    internal fun showProblem(context: Context, concern: ProblemConcern, words: ProblemWords) {
        createChannels(context)
        nm(context).notify(concern.notificationId, Notification.Builder(context, REMINDERS)
            .setSmallIcon(R.drawable.ic_receptor)
            .setContentTitle(words.title)
            .apply { words.text?.let { setContentText(it).setStyle(Notification.BigTextStyle().bigText(it)) } }
            .setContentIntent(openApp(context, concern.notificationId, concern.getDestination()))
            .setAutoCancel(true)
            .build())
    }

    internal fun clearProblem(context: Context, concern: ProblemConcern) = nm(context).cancel(concern.notificationId)

    fun isRequestChannelOff(manager: NotificationManager): Boolean = manager.areNotificationsEnabled() && !manager.canPostTo(REQUESTS)

    fun canShowAccessCheckIn(context: Context): Boolean = nm(context).canPostTo(ACCESS_REMINDERS)

    fun showAccessCheckIn(context: Context, agent: OwnerPermissions.Agent, access: WideAccess) {
        val connectionId = agent.connection.id
        val id = NotificationIds.accessCheckIn(connectionId)
        val text = buildAccessCheckInText(access.sinceMs?.let(::date), context::getStringWithArgs)
        nm(context).notify(id, Notification.Builder(context, ACCESS_REMINDERS)
            .setSmallIcon(R.drawable.ic_receptor)
            .setContentTitle(context.getString(R.string.notify_check_in_title, agent.connection.name, ModeText.toAccessName(agent.record.settings)))
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(openApp(context, id, MainActivity.OPEN_CONNECTIONS))
            .setGroup(buildUnbundledCheckInGroup(connectionId))
            .addAction(Notification.Action.Builder(null, context.getString(R.string.notify_check_in_keep),
                startService(context, id, BrokerService.ACTION_KEEP_ACCESS, connectionId)).build())
            .addAction(Notification.Action.Builder(null, context.getString(R.string.mode_back_to, AgentMode.BRAKE.label),
                buildStepDown(context, agent)).build())
            .quiet()
            .setAutoCancel(true)
            .build())
    }

    private fun buildStepDown(context: Context, agent: OwnerPermissions.Agent): PendingIntent {
        val connectionId = agent.connection.id
        if (!agent.record.settings.code.runsCode) {
            return startService(context, NotificationIds.accessCheckIn(connectionId), BrokerService.ACTION_STEP_DOWN, connectionId)
        }
        return PendingIntent.getActivity(context, NotificationIds.accessStepDown(connectionId),
            Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_STEP_DOWN, connectionId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun startService(context: Context, code: Int, action: String, id: String): PendingIntent = PendingIntent.getService(context, code,
        Intent(context, BrokerService::class.java).setAction(action).putExtra(BrokerServiceInput.EXTRA_ID, id),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    fun clearAccessCheckIn(context: Context, connectionId: String) = nm(context).cancel(NotificationIds.accessCheckIn(connectionId))

    fun clearRequest(context: Context, id: String) = nm(context).cancel(NotificationIds.request(id))

    fun clearTrigger(context: Context, id: String) = nm(context).cancel(NotificationIds.trigger(id))

    private fun buildUnbundledRequestGroup(r: Approvals.Request) = "request-${r.id}"

    private fun buildUnbundledCheckInGroup(connectionId: String) = "access-check-in-$connectionId"

    fun createChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(AGENT_MESSAGES, context.getString(R.string.agent_messages_title), NotificationManager.IMPORTANCE_LOW).apply {
            lockscreenVisibility = Notification.VISIBILITY_SECRET
        })
        nm.createNotificationChannel(NotificationChannel(REQUESTS, context.getString(R.string.notify_channel_requests), NotificationManager.IMPORTANCE_HIGH).apply {
            description = context.getString(R.string.notify_channel_requests_description)
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        })
        nm.createNotificationChannel(NotificationChannel(STATUS, context.getString(R.string.notify_channel_status), NotificationManager.IMPORTANCE_LOW).apply {
            description = context.getString(R.string.notify_channel_status_description)
        })
        nm.createNotificationChannel(NotificationChannel(REMINDERS, context.getString(R.string.notify_channel_reminders), NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = context.getString(R.string.notify_channel_reminders_description)
        })
        nm.createNotificationChannel(NotificationChannel(ACCESS_REMINDERS, context.getString(R.string.notify_channel_access_reminders), NotificationManager.IMPORTANCE_LOW).apply {
            description = context.getString(R.string.notify_channel_access_reminders_description)
        })
    }

    private fun NotificationManager.canPostTo(channel: String): Boolean =
        areNotificationsEnabled() && (getNotificationChannel(channel)?.importance ?: NotificationManager.IMPORTANCE_NONE) != NotificationManager.IMPORTANCE_NONE

    fun postAgentMessage(context: Context, sender: String, text: String) {
        val manager = nm(context)
        if (!manager.canPostTo(AGENT_MESSAGES)) throw receptor.core.cli.Reasons.fail(receptor.core.cli.Reason.UNAVAILABLE, "Allow agent notifications in Android settings.")
        val notification = Notification.Builder(context, AGENT_MESSAGES)
            .setSmallIcon(R.drawable.ic_receptor)
            .setContentTitle(context.getString(R.string.agent_messages_sender, sender))
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setVisibility(Notification.VISIBILITY_SECRET)
            .setLocalOnly(true)
            .setAllowSystemGeneratedContextualActions(false)
            .build()
        manager.notify(AGENT_MESSAGES, System.nanoTime().hashCode(), notification)
    }

    internal fun nm(context: Context) = context.getSystemService(NotificationManager::class.java)

    internal fun openApp(context: Context, code: Int, extra: String? = null) = PendingIntent.getActivity(context, code,
        Intent(context, MainActivity::class.java).apply { extra?.let { putExtra(MainActivity.EXTRA_OPEN, it) } }
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun Approvals.Request.findNumberChoices(): String? =
        match?.takeIf { kind == Approvals.Kind.SIGN_IN }?.choices?.joinToString(" · ")

    internal fun findRequestText(r: Approvals.Request, getText: (Int, List<Any>) -> String): String? {
        r.description?.fields?.let { fields ->
            val to = fields.firstOrNull { it.first == "To" }?.second
            val msg = fields.firstOrNull { it.first == "Message" }?.second
            if (to != null && msg != null) return getText(R.string.common_request_to, listOf(to.substringBefore(" +"), msg))
            fields.firstOrNull()?.let { return getText(R.string.notify_request_field, listOf(it.first, it.second)) }
        }
        return when (r.kind) {
            Approvals.Kind.SIGN_IN -> listOfNotNull(r.findNumberChoices(), ApprovalFlows.findRouteText(r.via, getText))
                .joinToString("\n").ifEmpty { null }
            Approvals.Kind.WORK_IN_APP, Approvals.Kind.ALLOW_SITE -> getText(R.string.notify_request_asked_by, listOf(r.who))
            else -> r.action
        }
    }

    fun request(context: Context, r: Approvals.Request, silent: Boolean = false) {
        val open = PendingIntent.getActivity(context, NotificationIds.request(r.id),
            Intent(context, ApprovalActivity::class.java).putExtra(ApprovalActivity.EXTRA_ID, r.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val no = PendingIntent.getBroadcast(context, NotificationIds.request(r.id),
            Intent(context, RequestReceiver::class.java).putExtra(ApprovalActivity.EXTRA_ID, r.id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val title = r.title
        val text = findRequestText(r, context::getStringWithArgs)
        val public = Notification.Builder(context, REQUESTS)
            .setSmallIcon(R.drawable.ic_receptor)
            .setContentTitle(r.toPublicTitle(context))
            .apply { r.findNumberChoices()?.let { setContentText(it) } }
            .build()
        val policy = requestAlertPolicy(silent, r.kind.opensOverLockScreen)
        val n = Notification.Builder(context, REQUESTS)
            .setSmallIcon(R.drawable.ic_receptor)
            .setContentTitle(title)
            .apply { if (text != null) setContentText(text).setStyle(Notification.BigTextStyle().bigText(text)) }
            .setCategory(Notification.CATEGORY_CALL)
            .setGroup(buildUnbundledRequestGroup(r))
            .setContentIntent(open)
            .apply { if (policy.useFullScreenIntent) setFullScreenIntent(open, true) }
            .addAction(Notification.Action.Builder(null, context.getString(if (r.kind == Approvals.Kind.SIGN_IN) R.string.approval_dont_connect else R.string.approval_dont_allow), no).build())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .apply { if (policy.isSilent) quiet() }
            .setPublicVersion(public)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setTimeoutAfter((r.endsAt - System.currentTimeMillis()).coerceAtLeast(1_000))
            .build()
        nm(context).notify(NotificationIds.request(r.id), n)
    }

    fun quietWhileShown(context: Context, r: Approvals.Request) {
        clearRequest(context, r.id)
    }

    fun restore(context: Context, r: Approvals.Request) = request(context, r, silent = true)

    internal data class RequestAlertPolicy(val useFullScreenIntent: Boolean, val isSilent: Boolean)

    internal fun requestAlertPolicy(silent: Boolean, opensOverLockScreen: Boolean): RequestAlertPolicy =
        RequestAlertPolicy(useFullScreenIntent = !silent && opensOverLockScreen, isSilent = silent)

    fun missed(context: Context, r: Approvals.Request) {
        val text = MissedRequest(r.who, clock(context, r.createdAt), r.act).toText(context::getStringWithArgs)
        nm(context).notify(("missed" + r.id).hashCode(), Notification.Builder(context, REMINDERS)
            .setSmallIcon(R.drawable.ic_receptor)
            .setContentTitle(context.getString(R.string.common_missed_requests_one))
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(openApp(context, 3, MainActivity.OPEN_ACTIVITY))
            .setAutoCancel(true)
            .build())
    }

    fun status(context: Context): Notification {
        val app = BrokerApp.of(context)
        val paused = app.access.isPaused()
        val connections = app.auth.connections()
        val last = app.activity.lastAgentLine()
        val outage = app.problems.outage
        val title = context.getString(findStatusTitle(paused, hasOutage = outage != null))
        val text = buildStatusText(paused, outage, connections.size, last, context::getStringWithArgs) { DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(it)) }
        val pause = PendingIntent.getService(context, 1,
            Intent(context, BrokerService::class.java).setAction(BrokerService.ACTION_PAUSE), PendingIntent.FLAG_IMMUTABLE)
        val public = Notification.Builder(context, STATUS)
            .setSmallIcon(R.drawable.ic_receptor)
            .setContentTitle(title)
            .setContentText(if (paused || outage != null || last == null) text else context.getString(R.string.notify_status_public_last, DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(last.at))))
            .build()
        return Notification.Builder(context, STATUS)
            .setSmallIcon(R.drawable.ic_receptor)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(openApp(context, 0, MainActivity.OPEN_HOME.takeIf { outage != null }))
            .setOngoing(true)
            .setPublicVersion(public)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .apply { if (!paused) addAction(Notification.Action.Builder(null, context.getString(R.string.notify_pause), pause).build()) }
            .build()
    }

    @StringRes
    internal fun findStatusTitle(paused: Boolean, hasOutage: Boolean): Int = when {
        paused -> R.string.notify_status_title_paused
        hasOutage -> R.string.notify_status_title_unreachable
        else -> R.string.notify_status_title_on
    }

    internal fun buildStatusText(
        paused: Boolean,
        outage: ProblemWords?,
        connectionCount: Int,
        last: ActivityFeed.Line?,
        getText: (Int, List<Any>) -> String,
        clockText: (Long) -> String,
    ): String = when {
        paused -> getText(R.string.notify_status_paused, emptyList())
        outage != null -> getText(R.string.home_link_down_reason, listOf(outage.title))
        connectionCount == 0 -> getText(R.string.common_nothing_connected, emptyList())
        last != null -> getText(R.string.notify_status_last, listOf(last.who, last.sentence.replaceFirstChar { it.lowercase() }, clockText(last.at)))
        else -> getText(toCountedStringId(R.string.notify_status_connections_one, R.string.notify_status_connections_other, connectionCount), listOf(connectionCount))
    }

    @Volatile private var lastStatusKey: String? = null

    fun refreshStatus(context: Context) {
        val app = BrokerApp.of(context)
        val manager = nm(context)
        val key = statusKey(manager.canPostTo(STATUS), app.access.isPaused(), app.problems.outage, app.auth.connections().size,
            app.activity.lastAgentLine())
        if (key == lastStatusKey) return
        if (key != null) manager.notify(STATUS_ID, status(context))
        lastStatusKey = key
    }

    internal fun statusKey(allowed: Boolean, paused: Boolean, outage: ProblemWords?, connectionCount: Int, last: ActivityFeed.Line?): String? =
        if (!allowed) null else listOf(paused, outage?.title, connectionCount, last?.who, last?.sentence, last?.at?.let { it / 60_000 }).joinToString("|")

    fun sentUnasked(context: Context, who: String, done: String?, detail: String?, noun: String) {
        val body = detail?.lineSequence()?.firstOrNull()?.takeIf { it.isNotBlank() } ?: context.getString(R.string.notify_unasked_body, noun)
        nm(context).notify(("unasked" + System.nanoTime()).hashCode(), Notification.Builder(context, STATUS)
            .setSmallIcon(R.drawable.ic_receptor)
            .setContentTitle(buildUnaskedTitle(who, done, context::getStringWithArgs))
            .setContentText(body)
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setContentIntent(openApp(context, 7, MainActivity.OPEN_ACTIVITY))
            .quiet()
            .setAutoCancel(true)
            .build())
    }

    fun burst(context: Context, who: String, count: Int, kind: Outbound) {
        val pause = PendingIntent.getService(context, 9,
            Intent(context, BrokerService::class.java).setAction(BrokerService.ACTION_PAUSE), PendingIntent.FLAG_IMMUTABLE)
        nm(context).notify(("burst${kind.noun}").hashCode(), Notification.Builder(context, REMINDERS)
            .setSmallIcon(R.drawable.ic_receptor)
            .setContentTitle(context.getString(kind.toBurstTitle(), who, count))
            .setContentText(context.getString(R.string.notify_burst_text))
            .setContentIntent(openApp(context, 10, MainActivity.OPEN_ACTIVITY))
            .addAction(Notification.Action.Builder(null, context.getString(R.string.notify_pause), pause).build())
            .setAutoCancel(true)
            .build())
    }

    fun triggerLeft(context: Context, triggerId: String, who: String, sentence: String, script: String, warning: String?) {
        val delete = PendingIntent.getService(context, triggerId.hashCode(),
            Intent(context, BrokerService::class.java).setAction(BrokerService.ACTION_DELETE_TRIGGER).putExtra(BrokerServiceInput.EXTRA_ID, triggerId),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val big = buildString {
            append(sentence)
            warning?.let { append("\n\n").append(it) }
            append("\n\n").append(script.lines().take(6).joinToString("\n"))
        }
        nm(context).notify(NotificationIds.trigger(triggerId), Notification.Builder(context, STATUS)
            .setSmallIcon(R.drawable.ic_receptor)
            .setContentTitle(context.getString(R.string.notify_trigger_title, who))
            .setContentText(sentence)
            .setStyle(Notification.BigTextStyle().bigText(big))
            .setContentIntent(openApp(context, triggerId.hashCode(), MainActivity.OPEN_CONNECTIONS))
            .addAction(Notification.Action.Builder(null, context.getString(R.string.notify_delete), delete).build())
            .quiet()
            .build())
    }
}

internal fun buildAccessCheckInText(sinceDate: String?, getText: (Int, List<Any>) -> String): String =
    if (sinceDate == null) getText(R.string.notify_check_in_text, emptyList()) else getText(R.string.notify_check_in_text_since, listOf(sinceDate))

internal fun ProblemConcern.getDestination(): String = when (this) {
    ProblemConcern.PHONE_NOT_LINKED -> MainActivity.OPEN_ADDRESS
    ProblemConcern.AGENT_SIGNED_OUT -> MainActivity.OPEN_CONNECTIONS
    ProblemConcern.MODULE_BLOCKED -> MainActivity.OPEN_MODULES
    ProblemConcern.ACTIVITY_CHANGED -> MainActivity.OPEN_ACTIVITY
    ProblemConcern.CONNECTION_STOPPED, ProblemConcern.ANDROID_ACCESS_OFF, ProblemConcern.USAGE_LIMIT -> MainActivity.OPEN_HOME
}

internal fun buildUnaskedTitle(who: String, done: String?, getText: (Int, List<Any>) -> String): String =
    done?.let { getText(R.string.notify_unasked_title, listOf(who, it.replaceFirstChar { c -> c.lowercase() })) }
        ?: getText(R.string.notify_unasked_acted, listOf(who))

@StringRes
internal fun Outbound.toBurstTitle(): Int = when (this) {
    Outbound.TEXTS -> R.string.notify_burst_texts
    Outbound.CALLS -> R.string.notify_burst_calls
    Outbound.ANSWERS -> R.string.notify_burst_answers
    Outbound.SHARES -> R.string.notify_burst_shares
    Outbound.WEBHOOKS -> R.string.notify_burst_webhooks
    Outbound.CHANGES -> R.string.notify_burst_changes
}
