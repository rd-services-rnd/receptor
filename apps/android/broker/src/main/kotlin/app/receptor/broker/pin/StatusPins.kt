package app.receptor.broker.pin

import receptor.core.modules.pin.SavedPinList
import receptor.core.policy.RiskSummary

internal object StatusPins {
    const val UNREADABLE = RiskSummary.SAVED_PINS_UNREADABLE

    fun toLine(pins: SavedPinList, readAppLabel: (String) -> String): String? {
        if (pins == SavedPinList.Failed) return UNREADABLE
        val apps = pins.listAppPackages().takeIf { it.isNotEmpty() } ?: return null
        return apps.joinToString(", ", transform = readAppLabel) + ": `receptor screen pin` types the saved PIN on their PIN screen"
    }
}
