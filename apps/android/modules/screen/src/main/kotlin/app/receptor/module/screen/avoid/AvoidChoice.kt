package app.receptor.module.screen.avoid

import app.receptor.uikit.apps.AppChoice
import app.receptor.uikit.apps.PickerLine
import app.receptor.uikit.apps.toPickerLines

internal sealed interface SavedAvoidList {
    val packages: Set<String>

    data class Saved(override val packages: Set<String>) : SavedAvoidList

    data class None(val isUnreadable: Boolean) : SavedAvoidList {
        override val packages get() = emptySet<String>()
    }

    companion object {
        fun from(read: Result<Set<String>?>): SavedAvoidList =
            read.fold({ if (it == null) None(isUnreadable = false) else Saved(it) }) { None(isUnreadable = true) }
    }
}

internal class AvoidableApps(installed: List<AppChoice>, val saved: SavedAvoidList) {
    private val lines = toPickerLines(installed)
    val avoided: List<PickerLine> = lines.filter { it.choice.packageName in saved.packages }
    val others: List<PickerLine> = lines - avoided.toSet()
    val missingCount: Int = saved.packages.size - avoided.size
}

internal data class AvoidChoice(val saved: SavedAvoidList, val chosen: Set<String>) {
    val isFirst: Boolean get() = saved is SavedAvoidList.None
    val canSave: Boolean get() = isFirst || chosen != saved.packages

    fun toggle(packageName: String, isAvoided: Boolean): Set<String> = if (isAvoided) chosen + packageName else chosen - packageName
}
