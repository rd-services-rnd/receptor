package app.receptor.module.sms

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.SystemClock
import android.telephony.SmsManager
import receptor.core.modules.texts.TextsRefusal
import receptor.core.runOrLetRecorderHandleFailure
import java.util.UUID

internal class SmsSend(private val context: Context) {
    fun sendAndAwaitSentResults(sms: SmsManager, to: String, parts: List<String>, deadlineMs: Long) {
        val results = SentResults(parts.size)
        val action = "$SENT_ACTION_PREFIX${UUID.randomUUID()}"
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                results.record(intent.getIntExtra(PART_EXTRA, NO_PART), resultCode)
            }
        }
        val sentIntents = ArrayList<PendingIntent>(parts.size)
        context.registerReceiver(receiver, IntentFilter(action), Context.RECEIVER_NOT_EXPORTED)
        try {
            for (part in parts.indices) {
                val intent = Intent(action).setPackage(context.packageName).putExtra(PART_EXTRA, part)
                val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_ONE_SHOT
                sentIntents.add(PendingIntent.getBroadcast(context, part, intent, flags))
            }
            if (parts.size == 1) sms.sendTextMessage(to, null, parts.single(), sentIntents.single(), null)
            else sms.sendMultipartTextMessage(to, null, ArrayList(parts), sentIntents, null)
            when (results.await(deadlineMs - SystemClock.uptimeMillis())) {
                SentResults.Outcome.SENT -> Unit
                SentResults.Outcome.FAILED -> throw TextsCallFailure(TextsRefusal.FAILED)
                SentResults.Outcome.TIMED_OUT -> throw TextsCallFailure(TextsRefusal.TIMEOUT)
            }
        } finally {
            TextsLog::recordFailure.runOrLetRecorderHandleFailure("Sent receiver removal failed") {
                context.unregisterReceiver(receiver)
            }
            for (intent in sentIntents) {
                TextsLog::recordFailure.runOrLetRecorderHandleFailure("Sent intent cancellation failed") { intent.cancel() }
            }
        }
    }

    private companion object {
        const val SENT_ACTION_PREFIX = "app.receptor.module.sms.SENT."
        const val PART_EXTRA = "part"
        const val NO_PART = -1
    }
}
