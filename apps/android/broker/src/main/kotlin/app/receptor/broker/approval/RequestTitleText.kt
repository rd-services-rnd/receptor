package app.receptor.broker.approval

import app.receptor.broker.R
import receptor.core.policy.RequestTitle

internal fun RequestTitle.toRequestText(getString: (Int, List<String>) -> String): String = toText { format, args ->
    val resource = when (format) {
        RequestTitle.Format.ACTION -> R.string.approval_title_action
        RequestTitle.Format.RUN_COMMAND -> R.string.approval_title_run_command
        RequestTitle.Format.LOOK_AT_FILE -> R.string.approval_title_look_at_file
        RequestTitle.Format.TAP_ELEMENT -> R.string.approval_title_tap_element
        RequestTitle.Format.TAP_IN_APP -> R.string.approval_title_tap_in_app
        RequestTitle.Format.TYPE_IN_APP -> R.string.approval_title_type_in_app
        RequestTitle.Format.APP_ALLOWANCE -> R.string.approval_title_app_allowance
    }
    getString(resource, args)
}
