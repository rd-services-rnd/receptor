package app.receptor.broker.ui.screens.module

import app.receptor.broker.modules.ModuleRow
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.ui.rememberSavedPins
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Group
import app.receptor.uikit.sheet.rememberResumeCount
import receptor.core.modules.pin.LockScreenPin
import receptor.core.modules.pin.SavedPinList

@Composable
internal fun SavedPinsSection(app: BrokerApp, row: ModuleRow, tick: Long) {
    val pins = rememberSavedPins(app, tick, rememberResumeCount())
    Gap()
    Group {
        item { ModuleSettingsRow(app, row, stringResource(R.string.modules_pin_app_pins), value = pins?.let { toAppPinCount(it) }) }
    }
}

@Composable
internal fun toAppPinCount(pins: SavedPinList): String? = when (pins) {
    is SavedPinList.Listed -> pins.listAppPackages().size.let { count ->
        if (count == 0) stringResource(R.string.modules_pin_none) else pluralStringResource(R.plurals.modules_pin_count, count, count)
    }
    SavedPinList.Failed, SavedPinList.NoProvider -> null
}

@Composable
internal fun rememberSavedLockScreenPin(app: BrokerApp, tick: Long, resumed: Int): LockScreenPin? =
    rememberSavedPins(app, tick, resumed)?.let(LockScreenPin::from)
