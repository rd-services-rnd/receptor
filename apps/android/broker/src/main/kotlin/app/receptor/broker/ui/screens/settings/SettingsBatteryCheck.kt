package app.receptor.broker.ui.screens.settings

import app.receptor.broker.R
import app.receptor.uikit.page.Tone

internal fun buildBatteryCheck(isUnrestricted: Boolean, getText: (Int) -> String, fix: () -> Unit): Check =
    if (isUnrestricted) Check(getText(R.string.settings_check_battery_free), Tone.Ok)
    else Check(getText(R.string.settings_check_battery_receptor), Tone.Ask, getText(R.string.settings_fix), fix)
