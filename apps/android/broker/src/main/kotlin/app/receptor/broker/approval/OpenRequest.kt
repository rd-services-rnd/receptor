package app.receptor.broker.approval

import android.content.Context
import android.content.Intent
import app.receptor.broker.ApprovalActivity

fun openRequest(context: Context, id: String) {
    context.startActivity(Intent(context, ApprovalActivity::class.java).putExtra(ApprovalActivity.EXTRA_ID, id))
}
