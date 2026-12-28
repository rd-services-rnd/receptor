package app.receptor.broker.ui.screens.module

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.receptor.broker.R
import receptor.core.modules.ModuleInterface

@StringRes
internal fun ModuleInterface.Standard.toOwnerNameRes(): Int = when (this) {
    ModuleInterface.Standard.SCREEN -> R.string.module_interface_screen
    ModuleInterface.Standard.SCREEN_PIN -> R.string.module_interface_screen_pin
    ModuleInterface.Standard.TEXTS -> R.string.module_interface_texts
    ModuleInterface.Standard.PLACES -> R.string.module_interface_places
    ModuleInterface.Standard.CODE -> R.string.module_interface_code
}

internal fun listOwnerNameRes(interfaces: Collection<ModuleInterface>): List<Int> =
    interfaces.mapNotNull(ModuleInterface::findStandard).distinct().sorted().map { it.toOwnerNameRes() }

@Composable
internal fun joinOwnerNames(interfaces: Collection<ModuleInterface>): String =
    listOwnerNameRes(interfaces).map { stringResource(it) }.joinToString(", ")
