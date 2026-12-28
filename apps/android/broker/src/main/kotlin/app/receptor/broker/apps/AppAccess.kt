package app.receptor.broker.apps

import androidx.annotation.StringRes
import app.receptor.broker.R
import app.receptor.broker.abilities.Abilities
import app.receptor.broker.storage.Prefs
import receptor.core.cli.Reason
import receptor.core.cli.Reasons

enum class AppAccess(
    @StringRes val title: Int,
    val isOn: (Prefs.AppRule) -> Boolean,
    val update: (Prefs.AppRule, Boolean) -> Prefs.AppRule,
) {
    READ(R.string.app_access_read, Prefs.AppRule::canRead, { rule, on -> rule.copy(canRead = on) }),
    ACT(R.string.app_access_act, Prefs.AppRule::canAct, { rule, on -> rule.copy(canAct = on) }),
    UNASKED(R.string.app_access_unasked, Prefs.AppRule::canActWithoutAsking, { rule, on -> rule.copy(canActWithoutAsking = on) }),
}

internal val Prefs.AppRule.hasRestrictions: Boolean get() = allowed && AppAccess.entries.any { !it.isOn(this) }

internal fun Prefs.AppRule?.requireScreenAccess(read: Boolean) {
    if (this == null || !allowed) return
    val permitted = if (read) canRead else canAct
    if (permitted) return
    val message = if (read) "Screen reading is off for this app." else "Screen interaction is off for this app."
    throw Reasons.fail(Reason.APP_NOT_ALLOWED, message, "The owner can change this under Abilities, Screen, Apps.")
}
