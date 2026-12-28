package receptor.core.screen

import receptor.core.policy.RecentCodes
import receptor.core.policy.Redact

class ScreenWindowText(val pkg: String?, val isActive: Boolean, val isLauncher: Boolean, val texts: List<String>)

object ScreenShotContent {
    enum class Verdict { CLEAR, SHOWS_CODE, NOTIFICATIONS_UNREADABLE, SHOWS_HIDDEN_NOTIFICATION, SHOWS_HIDDEN_APP }

    fun toVerdict(windows: List<ScreenWindowText>, hidden: HiddenNotificationText, recentCodes: RecentCodes, hiddenAppLabels: Set<String>): Verdict {
        fun isCode(text: String) = Redact.wouldHideCode(text) || (!Redact.showCodes() && recentCodes.leaks(text))
        fun isHiddenAppLabel(text: String) = text.trim() in hiddenAppLabels
        return when {
            windows.any { window -> window.texts.any(::isCode) } -> Verdict.SHOWS_CODE
            windows.any { window -> window.isActive && hidden.isUnreadableIn(window.pkg) } -> Verdict.NOTIFICATIONS_UNREADABLE
            windows.any { window -> window.texts.any { hidden.isShownIn(window.pkg, it) } } -> Verdict.SHOWS_HIDDEN_NOTIFICATION
            windows.any { window -> window.isLauncher && window.texts.any(::isHiddenAppLabel) } -> Verdict.SHOWS_HIDDEN_APP
            else -> Verdict.CLEAR
        }
    }
}
