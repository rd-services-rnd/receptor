package app.receptor.module.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import receptor.core.catchAndRecordFailure
import receptor.core.modules.texts.TextsEvent

class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        SmsWatch.onReceived(TextsLog::recordFailure) { parse(intent) }
    }

    private fun parse(intent: Intent): TextsEvent.Received? =
        TextsLog::recordFailure.catchAndRecordFailure("Invalid received text") {
            val parts = checkNotNull(Telephony.Sms.Intents.getMessagesFromIntent(intent))
            val first = checkNotNull(parts.firstOrNull())
            val from = checkNotNull(first.displayOriginatingAddress)
            require(parts.all { it.displayOriginatingAddress == from })
            val body = parts.joinToString("") { it.displayMessageBody.orEmpty() }
            TextsEvent.Received(from, body, first.timestampMillis)
        }.getOrNull()
}
