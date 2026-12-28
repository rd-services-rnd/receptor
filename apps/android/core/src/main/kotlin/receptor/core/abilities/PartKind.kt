package receptor.core.abilities

sealed interface PartKind {
    val grantKind: GrantKind
    val permissions: List<String> get() = emptyList()

    fun listAskablePermissions(sdkLevel: Int): List<String> = AskablePermissions.list(permissions, sdkLevel)

    fun toGrantKind(isShellInstalled: Boolean): GrantKind =
        if (grantKind.isHeldByShell && !isShellInstalled) GrantKind.INSTALL_SHELL else grantKind

    data class RuntimePermissions(override val permissions: List<String>) : PartKind {
        override val grantKind: GrantKind get() = GrantKind.RUNTIME_PERMISSIONS
    }

    data class PreciseLocation(override val permissions: List<String>) : PartKind {
        override val grantKind: GrantKind get() = GrantKind.RUNTIME_PERMISSIONS
    }

    data object BackgroundLocation : PartKind {
        override val permissions: List<String> get() = listOf(AskablePermissions.ACCESS_BACKGROUND_LOCATION)
        override val grantKind: GrantKind get() = GrantKind.BACKGROUND_LOCATION
    }

    data object HealthConnect : PartKind {
        override val grantKind: GrantKind get() = GrantKind.HEALTH_CONNECT
    }

    data class TextsPermissions(override val permissions: List<String>) : PartKind {
        override val grantKind: GrantKind get() = GrantKind.TEXTS_PERMISSIONS
    }

    data class ShellPermissions(override val permissions: List<String>) : PartKind {
        override val grantKind: GrantKind get() = GrantKind.SHELL_PERMISSIONS
    }

    data object ShellAllFiles : PartKind {
        override val grantKind: GrantKind get() = GrantKind.SHELL_ALL_FILES
    }

    data object NotificationAccess : PartKind {
        override val grantKind: GrantKind get() = GrantKind.NOTIFICATION_ACCESS
    }

    data object Accessibility : PartKind {
        override val grantKind: GrantKind get() = GrantKind.ACCESSIBILITY
    }

    data object UsageAccess : PartKind {
        override val grantKind: GrantKind get() = GrantKind.USAGE_ACCESS
    }
}
