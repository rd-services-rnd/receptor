package receptor.core.abilities

enum class GrantKind(val canBeRestricted: Boolean = false, val isHeldByShell: Boolean = false) {
    RUNTIME_PERMISSIONS,
    BACKGROUND_LOCATION,
    TEXTS_PERMISSIONS,
    HEALTH_CONNECT,
    INSTALL_SHELL,
    SHELL_PERMISSIONS(isHeldByShell = true),
    SHELL_ALL_FILES(isHeldByShell = true),
    NOTIFICATION_ACCESS(canBeRestricted = true),
    ACCESSIBILITY(canBeRestricted = true),
    USAGE_ACCESS,
    ;

    companion object {
        fun find(name: String?): GrantKind? = entries.firstOrNull { it.name == name }
    }
}
