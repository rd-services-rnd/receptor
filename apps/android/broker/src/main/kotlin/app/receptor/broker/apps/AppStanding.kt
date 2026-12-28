package app.receptor.broker.apps

import androidx.annotation.StringRes
import app.receptor.broker.R
import app.receptor.broker.storage.Prefs

internal enum class AppStanding(@StringRes val title: Int) {
    HIDDEN(R.string.abilities_hidden_by_you),
    ALLOWED(R.string.abilities_allowed),
    DECLINED(R.string.abilities_you_didnt_allow),
    ASKS(R.string.abilities_asks_first_time),
    ;

    companion object {
        fun find(rule: Prefs.AppRule?, isHidden: Boolean): AppStanding = when {
            isHidden -> HIDDEN
            rule == null -> ASKS
            rule.allowed -> ALLOWED
            else -> DECLINED
        }
    }
}
