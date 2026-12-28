package app.receptor.broker.ui.screens.module

import androidx.annotation.StringRes
import app.receptor.broker.R
import app.receptor.broker.modules.ModuleRow
import receptor.core.modules.ModuleStatus

@StringRes
internal fun ModuleRow.toStatusLabelRes(): Int = when (primary.status) {
    ModuleStatus.Blocked -> R.string.modules_blocked
    is ModuleStatus.Invalid -> R.string.modules_invalid
    is ModuleStatus.NeedsReapproval -> R.string.modules_review_changes
    ModuleStatus.On -> if (slots.any { it.status != ModuleStatus.On }) R.string.modules_new_sandbox else R.string.common_on
    ModuleStatus.Off -> if (slots.any { it.status is ModuleStatus.NeedsReapproval }) R.string.modules_review_changes else R.string.common_off
}
