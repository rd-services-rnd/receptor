package app.receptor.broker.phone

import app.receptor.broker.apps.AppGate
import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import app.receptor.broker.phone.HiddenNotifications
import app.receptor.broker.NotifListener
import app.receptor.broker.R
import app.receptor.broker.commands.Describe
import app.receptor.broker.risk.markSessionUntrustedAndWarn
import receptor.core.abilities.AbilityId
import receptor.core.abilities.PermissionRequestText
import receptor.core.apps.AppLabels.Fallback
import receptor.core.cli.Reason
import android.service.notification.StatusBarNotification
import receptor.core.Exit
import receptor.core.cli.ArgumentParser
import receptor.core.cli.NotificationInput
import receptor.core.cli.Call
import receptor.core.cli.Command
import receptor.core.cli.CommandFailure
import receptor.core.cli.Opt
import receptor.core.cli.Tier

private fun listener(): NotifListener =
    NotifListener.instance ?: throw notificationAccessOff()

internal fun notificationAccessOff(ability: AbilityId = AbilityId.NOTIFICATIONS) = receptor.core.cli.Reasons.fail(Reason.ABILITY_OFF, "Android has turned off Receptor's notification access.", PermissionRequestText.toAskHint(ability))

fun visibleNotifications(app: BrokerApp): List<StatusBarNotification> {
    return listener().activeNotifications.orEmpty()
        .filter { !HiddenNotifications.isHidden(app, it.packageName) }
        .sortedByDescending { it.postTime }
}

class NotifList(private val app: BrokerApp) : Command() {
    override val arguments = ArgumentParser(NotificationInput::parseList)
    override fun describe(call: Call) = receptor.core.cli.Description(app.getString(R.string.approval_read_notifications), done = "Read notifications")
    override val name = "notif list"
    override val summary = "Notifications showing now, newest first"
    override val tier = Tier.READ
    override val listing = true
    override val options = listOf(Opt("app", "PACKAGE", "only this app"))

    override suspend fun run(call: Call): Int {
        val input = call.arguments(arguments)
        val since = input.since.getOrThrow().toEpochMillis({ 0L }, System::currentTimeMillis, java.time.ZoneId::systemDefault)
        val pkg = input.packageName
        val items = visibleNotifications(app).filter { (pkg == null || it.packageName == pkg) && it.postTime >= since }
        markSessionUntrustedAndWarn(app, call, "notification text")
        call.emitList(items.map { NotifListener.describe(app, it, full = false) })
        return Exit.OK
    }
}

class NotifRead(private val app: BrokerApp) : Command() {
    override val arguments = ArgumentParser(NotificationInput::parseItem)
    override fun describe(call: Call) = Describe.notif(app, call, call.arguments(arguments).description)
    override val name = "notif read"
    override val usage = "<id>"
    override val summary = "Everything in one notification: full text, messages, actions"
    override val tier = Tier.READ

    override suspend fun run(call: Call): Int {
        val id = call.arguments(arguments).id.getOrThrow()
        val sbn = visibleNotifications(app).firstOrNull { NotifListener.idOf(it) == id }
            ?: throw CommandFailure(Exit.FAILED, "no notification $id showing now")
        markSessionUntrustedAndWarn(app, call, "notification text")
        call.emit(NotifListener.describe(app, sbn, full = true))
        return Exit.OK
    }
}

private fun getNotification(app: BrokerApp, input: NotificationInput.Item): StatusBarNotification {
    val id = input.id.getOrThrow()
    return visibleNotifications(app).firstOrNull { NotifListener.idOf(it) == id }
        ?: throw CommandFailure(Exit.FAILED, "no notification $id showing now")
}

class NotifDismiss(private val app: BrokerApp) : Command() {
    override val arguments = ArgumentParser(NotificationInput::parseDismiss)
    override val name = "notif dismiss"
    override val usage = "(<id>... | --app PACKAGE | --all)"
    override val summary = "Clear notifications: some by id, every one from an app, or all"
    override val tier = Tier.ACT
    override val options = listOf(
        Opt("app", "PACKAGE", "clear every notification from this app"),
        Opt("all", null, "clear every notification agents can see"),
    )

    private fun targets(call: Call): List<StatusBarNotification> {
        val visible = visibleNotifications(app)
        return when (val target = call.arguments(arguments).target) {
            NotificationInput.Target.All -> visible.filter { it.isClearable }
            is NotificationInput.Target.App -> visible.filter { it.packageName == target.packageName && it.isClearable }
            is NotificationInput.Target.Ids -> target.values.getOrThrow()
                .map { id -> visible.firstOrNull { NotifListener.idOf(it) == id } ?: throw CommandFailure(Exit.FAILED, "no notification $id showing now") }
        }
    }

    override fun describe(call: Call): receptor.core.cli.Description? {
        val list = runCatching { targets(call) }.onFailure { BrokerLog.recordFailure("Could not find notification description targets") }.getOrNull() ?: return Describe.notif(app, call, call.arguments(arguments).description)
        if (list.size == 1 && call.arguments(arguments).hasOnePositional) return Describe.notif(app, call, call.arguments(arguments).description)
        val apps = list.map { app.labels.readOrUsePackageName(it.packageName, Fallback.MISSING_PACKAGE) }.distinct()
        val from = if (apps.size == 1) " from ${apps[0]}" else ""
        return receptor.core.cli.Description("Clear ${list.size} notifications", listOf("From" to apps.joinToString(", ").ifEmpty { "none" }),
            done = "Cleared ${list.size} notification${if (list.size == 1) "" else "s"}$from")
    }

    override suspend fun run(call: Call): Int {
        val list = targets(call)
        list.forEach { listener().cancelNotification(it.key) }
        call.out("${list.size} of ${list.size} cleared")
        return Exit.OK
    }
}

class NotifSnooze(private val app: BrokerApp) : Command() {
    override val arguments = ArgumentParser(NotificationInput::parseSnooze)
    override fun describe(call: Call) = Describe.notif(app, call, call.arguments(arguments).item.description)
    override val name = "notif snooze"
    override val usage = "<id> <duration>"
    override val summary = "Hide a notification for a while (e.g. 30m)"
    override val tier = Tier.ACT

    override suspend fun run(call: Call): Int {
        val input = call.arguments(arguments)
        val sbn = getNotification(app, input.item)
        val durationMs = input.durationMs.getOrThrow()
        listener().snoozeNotification(sbn.key, durationMs)
        return Exit.OK
    }
}

class NotifOpen(private val app: BrokerApp) : Command() {
    override val arguments = ArgumentParser(NotificationInput::parseItem)
    override fun describe(call: Call) = Describe.notif(app, call, call.arguments(arguments).description)
    override val name = "notif open"
    override val usage = "<id>"
    override val summary = "Open a notification, as if tapped"
    override val tier = Tier.ACT

    override suspend fun run(call: Call): Int {
        val sbn = getNotification(app, call.arguments(arguments))
        val pi = sbn.notification.contentIntent ?: throw CommandFailure(Exit.FAILED, "that notification doesn't open anything")
        AppGate.admit(app, call, sbn.packageName)
        val options = android.app.ActivityOptions.makeBasic()
            .setPendingIntentBackgroundActivityStartMode(android.app.ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
        pi.send(app, 0, null, null, null, null, options.toBundle())
        return Exit.OK
    }
}
