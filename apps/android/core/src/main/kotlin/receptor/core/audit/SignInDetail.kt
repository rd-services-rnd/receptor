package receptor.core.audit

import receptor.core.policy.AgentMode
import receptor.core.policy.ModeChoice
import receptor.core.policy.ModeView

object SignInDetail {
    private const val CLIENT_ID_PREFIX = " ("
    private const val MODE_PREFIX = " mode="

    fun build(name: String, clientId: String, mode: ModeView): String = "$name$CLIENT_ID_PREFIX$clientId)$MODE_PREFIX${mode.key}"

    fun toAgentName(detail: String): String = detail.substringBeforeLast(CLIENT_ID_PREFIX)

    fun findMode(detail: String): ModeView? {
        val key = detail.substringAfterLast(MODE_PREFIX, "")
        if (key == ModeChoice.CUSTOM_KEY) return ModeView.Custom(sameAs = null)
        return AgentMode.find(key)?.let(ModeView::Named)
    }
}
