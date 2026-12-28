package app.receptor.broker

import app.receptor.broker.approval.Approvals
import app.receptor.broker.notify.BrokerNotifications
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import receptor.core.android.RequestIdInput

class RequestReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = when (val input = RequestIdInput.parse(intent.getStringExtra(ApprovalActivity.EXTRA_ID))) {
            RequestIdInput.Missing -> return
            is RequestIdInput.Id -> input.value
        }
        declineAndClear(id, { BrokerApp.of(context).approvals.answer(it, Approvals.Reply(false)) }) {
            BrokerNotifications.clearRequest(context, it)
        }
    }

    internal companion object {
        fun declineAndClear(id: String, answerDecline: (String) -> Boolean, clearNotification: (String) -> Unit) {
            answerDecline(id)
            clearNotification(id)
        }
    }
}
