package app.receptor.broker.screen

import app.receptor.broker.BrokerApp
import receptor.core.policy.Redact

internal object ScreenText {
    fun redact(app: BrokerApp, text: String?): String? {
        if (text != null && !Redact.showCodes() && app.recentCodes.leaks(text)) return Redact.MARK
        return Redact.codes(text)
    }
}
