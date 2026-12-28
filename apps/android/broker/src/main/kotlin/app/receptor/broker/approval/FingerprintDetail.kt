package app.receptor.broker.approval

import app.receptor.broker.approval.Approvals
import app.receptor.broker.R

internal fun findFingerprintDetail(r: Approvals.Request, getText: (Int, List<Any>) -> String): String? {
    if (r.steps.isNotEmpty()) return null
    val fields = r.description?.fields ?: return null
    fun field(name: String) = fields.firstOrNull { it.first == name }?.second
    val to = field("To")
    val message = field("Message")?.lineSequence()?.firstOrNull()
    return when {
        to != null && message != null -> getText(R.string.common_request_to, listOf(to, message))
        to != null -> getText(R.string.approval_fingerprint_to, listOf(to))
        else -> fields.firstOrNull()?.second
    }
}
