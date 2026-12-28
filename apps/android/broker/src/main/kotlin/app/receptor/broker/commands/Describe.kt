package app.receptor.broker.commands

import app.receptor.broker.apps.AppIntent
import app.receptor.broker.apps.AppLaunch
import app.receptor.broker.apps.AppOpen
import app.receptor.broker.apps.AppStop
import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import app.receptor.broker.NotifListener
import app.receptor.broker.screen.ScreenMemory
import app.receptor.broker.screen.ScreenText
import app.receptor.broker.phone.visibleNotifications
import receptor.core.apps.AppLabels.Fallback
import receptor.core.cli.Call
import receptor.core.cli.Description
import receptor.core.cli.screen.ScreenDescriptionInput

object Describe {
    private fun label(app: BrokerApp, pkg: String?) = pkg?.let { app.labels.readOrUsePackageName(it, Fallback.HEALTH_CONNECT) }

    fun screen(app: BrokerApp, call: Call, input: ScreenDescriptionInput): Description? {
        val node = when (val reference = input.reference) {
            ScreenDescriptionInput.Reference.None -> null
            is ScreenDescriptionInput.Reference.Id -> ScreenMemory.find(call.caller.connectionId, reference.value)
        }
        val appName = label(app, node?.node?.packageName ?: call.firstAdmittedPackage ?: app.screen.frontPackage) ?: "the app in front"
        val context = node?.let {
            val className = ScreenText.redact(app, it.node.className)
            val text = it.node.text ?: it.node.desc
            ScreenDescriptionInput.Node.Present(text, className)
        }
            ?: ScreenDescriptionInput.Node.Missing
        return input.toDescription(call.command.name, appName, context)
    }

    fun app(app: BrokerApp, call: Call): Description? {
        return when (val command = call.command) {
            is AppLaunch -> {
                val name = label(app, call.arguments(command.arguments).name.getOrNull())?.takeUnless { it.contains('.') && !it.contains(' ') } ?: "an app"
                Description("Open $name", done = "Opened $name", app = name.takeIf { it != "an app" })
            }
            is AppOpen -> {
                val input = call.arguments(command.arguments)
                val link = input.uri.getOrDefault("")
                val target = label(app, input.packageName)
                Description("Open a link" + (target?.let { " in $it" } ?: ""), listOf("Link" to link), done = "Opened a link" + (target?.let { " in $it" } ?: ""), app = target)
            }
            is AppStop -> label(app, call.arguments(command.arguments).name.getOrNull())?.let { Description("Close $it", done = "Closed $it", app = it) }
            is AppIntent -> {
                val input = call.arguments(command.arguments)
                val resolved = input.namedPackage ?: runCatching {
                    val i = android.content.Intent(input.action)
                    input.data?.let { i.data = android.net.Uri.parse(it) }
                    app.packageManager.resolveActivity(i, 0)?.activityInfo?.packageName
                }.onFailure { BrokerLog.recordFailure("Could not resolve activity description") }.getOrNull()
                val target = label(app, resolved)
                val title = when (input.action.substringAfterLast('.')) {
                    "SEND", "SEND_MULTIPLE" -> "Share to $target"
                    "EDIT" -> "Edit in $target"
                    "SENDTO" -> "Write a message in $target"
                    else -> "Open $target"
                }
                if (target == null) null
                else Description(title, listOfNotNull(input.data?.let { toIntentDataField(it, target) }), done = "Opened $target", app = target)
            }
            else -> null
        }
    }

    fun toIntentDataField(data: String, target: String): Pair<String, String> =
        if (isWebLink(data)) "Link" to data else "Data passed to $target" to data

    private fun isWebLink(data: String): Boolean =
        data.startsWith("https://", ignoreCase = true) || data.startsWith("http://", ignoreCase = true)

    fun notif(app: BrokerApp, call: Call, input: receptor.core.cli.NotificationInput.Description): Description? {
        val id = input.id
        val sbn = runCatching { visibleNotifications(app).firstOrNull { NotifListener.idOf(it) == id } }
            .onFailure { BrokerLog.recordFailure("Could not read notification description") }.getOrNull()
        val from = sbn?.let { app.labels.readOrUsePackageName(it.packageName, Fallback.MISSING_PACKAGE) }
        val title = sbn?.notification?.extras?.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString()
        val fields = listOfNotNull(from?.let { "From" to it }, title?.let { "Title" to it })
        return when (call.command.name) {
            "notif dismiss" -> Description("Clear a notification", fields, done = "Cleared a notification" + (from?.let { " from $it" } ?: ""))
            "notif snooze" -> Description("Snooze a notification", fields + listOfNotNull(input.duration?.let { "For" to it }),
                done = "Snoozed a notification" + (from?.let { " from $it" } ?: ""))
            "notif open" -> Description("Open a notification", fields, done = "Opened a notification" + (from?.let { " from $it" } ?: ""), app = from)
            "notif read" -> Description("Read a notification", done = "Read a notification" + (from?.let { " from $it" } ?: ""))
            else -> null
        }
    }
}
