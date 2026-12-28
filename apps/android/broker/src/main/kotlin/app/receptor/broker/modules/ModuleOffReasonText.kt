package app.receptor.broker.modules

import androidx.annotation.StringRes
import app.receptor.broker.R
import receptor.core.modules.ModuleOffReason

@StringRes
internal fun ModuleOffReason.toReasonText(): Int = when (this) {
    ModuleOffReason.REMOVED -> R.string.feed_module_off_removed
    ModuleOffReason.REINSTALLED -> R.string.feed_module_off_reinstalled
    ModuleOffReason.NOT_OFFERED -> R.string.feed_module_off_not_offered
    ModuleOffReason.MORE_ANDROID_ACCESS -> R.string.feed_module_off_more_access
    ModuleOffReason.MISSING_REQUIREMENT -> R.string.feed_module_off_missing_requirement
}
