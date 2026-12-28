package receptor.core.abilities

sealed interface GrantAction {
    data class RequestPermissions(val permissions: List<String>) : GrantAction
    data object OpenAppInfo : GrantAction
    data object OpenNotificationSettings : GrantAction
    data object NothingToAsk : GrantAction
    data object ChooseHealthData : GrantAction
    data object OpenTextsPermissions : GrantAction
    data object InstallShell : GrantAction
    data class AskShellForPermissions(val permissions: List<String>) : GrantAction
    data object AskShellForAllFiles : GrantAction
    data class OpenAccessPage(val kind: GrantKind) : GrantAction

    companion object {
        fun build(kind: GrantKind, permissions: List<String>, held: Set<String>, blocked: Set<String>): GrantAction = when (kind) {
            GrantKind.RUNTIME_PERMISSIONS, GrantKind.BACKGROUND_LOCATION -> buildPermissionAction(permissions, held, blocked)
            GrantKind.TEXTS_PERMISSIONS -> if (permissions.all { it in held }) NothingToAsk else OpenTextsPermissions
            GrantKind.HEALTH_CONNECT -> ChooseHealthData
            GrantKind.INSTALL_SHELL -> InstallShell
            GrantKind.SHELL_PERMISSIONS -> AskShellForPermissions(permissions)
            GrantKind.SHELL_ALL_FILES -> AskShellForAllFiles
            GrantKind.NOTIFICATION_ACCESS, GrantKind.ACCESSIBILITY, GrantKind.USAGE_ACCESS -> OpenAccessPage(kind)
        }

        private fun buildPermissionAction(permissions: List<String>, held: Set<String>, blocked: Set<String>): GrantAction {
            val missing = permissions.filterNot { it in held }
            val askable = missing.filterNot { it in blocked }
            return when {
                missing.isEmpty() -> NothingToAsk
                askable.isEmpty() -> forBlockedPermissions(missing)
                else -> RequestPermissions(askable)
            }
        }

        fun forBlockedPermissions(missingOrRefused: Collection<String>): GrantAction =
            if (missingOrRefused.isNotEmpty() && missingOrRefused.all { it == AskablePermissions.POST_NOTIFICATIONS }) {
                OpenNotificationSettings
            } else {
                OpenAppInfo
            }
    }
}
