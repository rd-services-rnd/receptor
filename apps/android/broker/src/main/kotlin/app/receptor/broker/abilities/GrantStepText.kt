package app.receptor.broker.abilities

import androidx.annotation.StringRes
import app.receptor.broker.R
import receptor.core.abilities.GrantKind
import receptor.core.abilities.GrantStep
import receptor.core.toAndList

object GrantStepText {
    data class Text(
        @StringRes val title: Int,
        @StringRes val line: Int,
        @StringRes val button: Int,
        val partNames: List<Int> = emptyList(),
    ) {
        fun buildLine(getText: (Int, List<Any>) -> String): String =
            if (partNames.isEmpty()) getText(line, emptyList())
            else getText(line, listOf(partNames.map { getText(it, emptyList()) }.toAndList()))
    }

    fun toText(kind: GrantKind, isBlocked: Boolean): Text = toText(GrantStep(kind), isBlocked)

    fun toText(step: GrantStep, isBlocked: Boolean): Text {
        val partNames = Abilities.listPartNames(step.kind, step.permissions)
        return when (step.kind) {
            GrantKind.RUNTIME_PERMISSIONS -> toRuntimePermissionsText(partNames, isBlocked)
            GrantKind.BACKGROUND_LOCATION -> toBackgroundLocationText(isBlocked)
            GrantKind.TEXTS_PERMISSIONS -> Text(partNames.singleOrNull() ?: R.string.abilities_part_text_messages,
                R.string.grants_texts_line, R.string.abilities_open)
            GrantKind.HEALTH_CONNECT -> Text(R.string.abilities_part_health_connect, R.string.abilities_health_choose_intro, R.string.abilities_health_choose)
            GrantKind.INSTALL_SHELL -> Text(R.string.setup_connection_service, R.string.grants_install_shell_line, R.string.common_download)
            GrantKind.SHELL_PERMISSIONS -> toShellPermissionsText(partNames)
            GrantKind.SHELL_ALL_FILES -> Text(R.string.abilities_part_all_files, R.string.grants_shell_all_files_line, R.string.abilities_open)
            GrantKind.NOTIFICATION_ACCESS -> Text(R.string.abilities_part_notification_access, R.string.grants_notification_access_line, R.string.abilities_open)
            GrantKind.ACCESSIBILITY -> Text(R.string.abilities_part_accessibility, R.string.grants_accessibility_line, R.string.abilities_open)
            GrantKind.USAGE_ACCESS -> Text(R.string.abilities_part_usage_access, R.string.grants_usage_access_line, R.string.abilities_open)
        }
    }

    private fun toRuntimePermissionsText(partNames: List<Int>, isBlocked: Boolean): Text {
        val line = when {
            isBlocked && partNames.isNotEmpty() -> R.string.grants_permissions_wont_ask_again
            isBlocked -> R.string.abilities_wont_ask_again
            partNames.isNotEmpty() -> R.string.grants_permissions_line
            else -> R.string.grants_runtime_line
        }
        val button = if (isBlocked) R.string.abilities_open_permissions else R.string.abilities_allow
        return Text(partNames.singleOrNull() ?: R.string.grants_runtime_title, line, button, partNames)
    }

    private fun toBackgroundLocationText(isBlocked: Boolean): Text =
        if (isBlocked) Text(R.string.grants_background_location_title, R.string.grants_background_location_wont_ask_again, R.string.abilities_open_permissions)
        else Text(R.string.grants_background_location_title, R.string.grants_background_location_line, R.string.abilities_allow)

    private fun toShellPermissionsText(partNames: List<Int>): Text {
        val line = if (partNames.isNotEmpty()) R.string.grants_permissions_line else R.string.grants_shell_permissions_line
        return Text(partNames.singleOrNull() ?: R.string.grants_shell_permissions_title, line, R.string.abilities_allow, partNames)
    }
}
