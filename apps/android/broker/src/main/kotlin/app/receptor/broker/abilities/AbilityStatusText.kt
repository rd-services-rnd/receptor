package app.receptor.broker.abilities

import androidx.annotation.StringRes
import app.receptor.broker.R
import receptor.core.abilities.AbilityStatus

object AbilityStatusText {
    @StringRes
    fun toLabel(status: AbilityStatus): Int = when (status) {
        AbilityStatus.NOT_ON_THIS_PHONE -> R.string.abilities_status_not_here
        AbilityStatus.OFF -> R.string.common_off
        AbilityStatus.NEEDS_ACCESS -> R.string.abilities_needs_android_access
        AbilityStatus.CHECKING_ACCESS -> R.string.abilities_status_checking_access
        AbilityStatus.PARTLY_ON -> R.string.abilities_status_partly_on
        AbilityStatus.ON -> R.string.abilities_status_on
    }

    @StringRes
    fun toAndroidLabel(status: AbilityStatus): Int = when (status) {
        AbilityStatus.ON -> R.string.abilities_allowed
        AbilityStatus.PARTLY_ON -> R.string.abilities_partly_allowed
        AbilityStatus.NEEDS_ACCESS, AbilityStatus.OFF -> R.string.abilities_not_allowed
        AbilityStatus.CHECKING_ACCESS, AbilityStatus.NOT_ON_THIS_PHONE -> toLabel(status)
    }
}
