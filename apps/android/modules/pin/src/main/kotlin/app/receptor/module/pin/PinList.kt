package app.receptor.module.pin

import app.receptor.uikit.apps.AppChoice
import receptor.core.modules.pin.PinTarget

internal data class AppPinRow(val target: String, val name: String, val state: SavedPinState)

internal class PinList(val lockScreen: SavedPinState, val apps: List<AppPinRow>, val otherApps: List<AppChoice>, val hasRoom: Boolean) {
    companion object {
        fun read(store: PinStore, installed: List<AppChoice>): PinList {
            val names = installed.associate { it.packageName to it.label }
            val targets = store.listTargets()
            return PinList(
                lockScreen = store.getState(PinTarget.LOCK_SCREEN),
                apps = targets.map { AppPinRow(it, names[it] ?: it, store.getState(it)) }.sortedBy { it.name.lowercase() },
                otherApps = installed.filterNot { it.packageName in targets },
                hasRoom = store.hasRoom(),
            )
        }
    }
}
