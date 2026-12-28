package app.receptor.broker

import app.receptor.broker.apps.buildAppLabels
import app.receptor.broker.notify.BrokerNotifications
import receptor.core.apps.AppLabels.Fallback
import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.policy.Redact
import receptor.core.sha256Hex
import java.time.Instant

class NotifListener : NotificationListenerService() {
    override fun onListenerConnected() { instance = this }
    override fun onListenerDisconnected() { if (instance === this) instance = null }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName && sbn.notification.channelId == BrokerNotifications.AGENT_MESSAGES) return
        BrokerApp.of(this).events.notificationPosted(sbn)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName && sbn.notification.channelId == BrokerNotifications.AGENT_MESSAGES) return
        BrokerApp.of(this).events.notificationRemoved(sbn)
    }

    companion object {
        private val TEXT_KEYS = listOf(
            Notification.EXTRA_TITLE, Notification.EXTRA_TEXT, Notification.EXTRA_BIG_TEXT, Notification.EXTRA_SUB_TEXT, Notification.EXTRA_CONVERSATION_TITLE,
        )

        @Volatile var instance: NotifListener? = null

        fun isEnabled(context: Context): Boolean =
            NotificationListenerService::class.java.let {
                val nm = context.getSystemService(android.app.NotificationManager::class.java)
                nm.isNotificationListenerAccessGranted(ComponentName(context, NotifListener::class.java))
            }

        fun idOf(sbn: StatusBarNotification) = sha256Hex(sbn.key).take(8)


        fun listTexts(n: Notification): List<String> {
            val single = TEXT_KEYS.map { n.extras.getCharSequence(it) }
            val lines = n.extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES).orEmpty().toList()
            val messages = n.extras.getParcelableArray(Notification.EXTRA_MESSAGES, android.os.Parcelable::class.java)
                ?.let(Notification.MessagingStyle.Message::getMessagesFromBundleArray).orEmpty().map { it.text }
            val actions = n.actions.orEmpty().map { it.title }
            return (single + lines + messages + actions).mapNotNull { it?.toString() }
        }

        fun describe(context: Context, sbn: StatusBarNotification, full: Boolean): JsonObject {
            val n = sbn.notification
            val e: Bundle = n.extras
            val shownTogether = listTexts(n)
            fun hideCodes(text: CharSequence?) = Redact.codes(text?.toString(), shownTogether)
            fun text(key: String) = hideCodes(e.getCharSequence(key))
            return buildJsonObject {
                put("id", idOf(sbn))
                put("time", Instant.ofEpochMilli(sbn.postTime).toString())
                put("app", buildAppLabels(context).readOrUsePackageName(sbn.packageName, Fallback.MISSING_PACKAGE))
                put("package", sbn.packageName)
                text(Notification.EXTRA_TITLE)?.let { put("title", it) }
                text(Notification.EXTRA_TEXT)?.let { put("text", it) }
                n.category?.let { put("category", it) }
                if (full) {
                    text(Notification.EXTRA_BIG_TEXT)?.let { put("big_text", it) }
                    text(Notification.EXTRA_SUB_TEXT)?.let { put("sub_text", it) }
                    text(Notification.EXTRA_CONVERSATION_TITLE)?.let { put("conversation", it) }
                    e.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.let { lines ->
                        put("lines", JsonArray(lines.map { JsonPrimitive(hideCodes(it)) }))
                    }
                    e.getParcelableArray(Notification.EXTRA_MESSAGES, android.os.Parcelable::class.java)?.let { msgs ->
                        put("messages", JsonArray(Notification.MessagingStyle.Message.getMessagesFromBundleArray(msgs).map { m ->
                            buildJsonObject {
                                put("time", Instant.ofEpochMilli(m.timestamp).toString())
                                put("from", m.senderPerson?.name?.toString() ?: "me")
                                put("text", hideCodes(m.text) ?: "")
                            }
                        }))
                    }
                    n.actions?.let { actions ->
                        put("actions", JsonArray(actions.map { a ->
                            buildJsonObject {
                                put("title", hideCodes(a.title) ?: "")
                                put("reply", a.remoteInputs?.isNotEmpty() == true)
                            }
                        }))
                    }
                    put("ongoing", sbn.isOngoing)
                    put("clearable", sbn.isClearable)
                }
                put("untrusted", true)
            }
        }
    }
}
