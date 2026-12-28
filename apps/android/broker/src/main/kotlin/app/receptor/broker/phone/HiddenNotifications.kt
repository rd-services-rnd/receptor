package app.receptor.broker.phone

import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import app.receptor.broker.NotifListener
import app.receptor.broker.abilities.Abilities
import receptor.core.wire.Wire
import receptor.core.apps.AppLabels.Fallback
import android.app.Notification
import android.os.Parcelable
import android.service.notification.StatusBarNotification
import receptor.core.cli.Reason
import receptor.core.cli.Reasons
import receptor.core.screen.HiddenNotificationText
import receptor.core.screen.ReadableNodes

object HiddenNotifications {
    fun isHidden(app: BrokerApp, pkg: String): Boolean =
        pkg in Wire.RECEPTOR_PACKAGES || app.denyList.isDenied(pkg)

    fun readText(app: BrokerApp): HiddenNotificationText {
        val active = NotifListener.instance?.activeNotifications ?: return HiddenNotificationText.Unknown
        val texts = BrokerLog.catchAndRecordFailure("Hidden notification text unreadable") {
            active.filter { isHidden(app, it.packageName) }.flatMap { listTextFields(app, it) }
        }.getOrNull() ?: return HiddenNotificationText.Unknown
        return HiddenNotificationText.Known(texts)
    }

    fun getReadableNodes(app: BrokerApp, pkg: String?): ReadableNodes {
        val nodes = ReadableNodes(pkg, readText(app))
        if (nodes.isUnreadable) throw buildUnreadableRefusal()
        return nodes
    }

    fun buildUnreadableRefusal() = Reasons.fail(Reason.HIDDEN,
        "Without notification access, Receptor can't tell which notifications here come from hidden apps.",
        "The owner can turn notification access on in Receptor, under Abilities, Notifications.")

    private fun listTextFields(app: BrokerApp, sbn: StatusBarNotification): List<String> {
        val n = sbn.notification
        val e = n.extras
        val fields = listOf(
            Notification.EXTRA_TITLE, Notification.EXTRA_TITLE_BIG, Notification.EXTRA_TEXT, Notification.EXTRA_BIG_TEXT,
            Notification.EXTRA_SUB_TEXT, Notification.EXTRA_SUMMARY_TEXT, Notification.EXTRA_INFO_TEXT, Notification.EXTRA_CONVERSATION_TITLE,
        ).mapNotNull { e.getCharSequence(it)?.toString() }
        val arrays = listOf(Notification.EXTRA_TEXT_LINES, Notification.EXTRA_REMOTE_INPUT_HISTORY)
            .flatMap { e.getCharSequenceArray(it).orEmpty().map(CharSequence::toString) }
        val messages = listOf(Notification.EXTRA_MESSAGES, Notification.EXTRA_HISTORIC_MESSAGES)
            .mapNotNull { e.getParcelableArray(it, Parcelable::class.java) }
            .flatMap { Notification.MessagingStyle.Message.getMessagesFromBundleArray(it) }
            .flatMap { listOfNotNull(it.text?.toString(), it.senderPerson?.name?.toString()) }
        val actions = n.actions.orEmpty().mapNotNull { it.title?.toString() }
        val label = app.labels.readOrUsePackageName(sbn.packageName, Fallback.ANY_FAILURE)
        return fields + arrays + messages + actions + listOfNotNull(n.tickerText?.toString(), label)
    }
}
