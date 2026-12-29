package receptor.core.abilities

import receptor.core.update.InstallSource

enum class RestrictedGuide { NEVER, AT_ONCE, AFTER_A_TRY }

enum class GrantKind(private val guide: RestrictedGuide = RestrictedGuide.NEVER, val isHeldByShell: Boolean = false) {
    RUNTIME_PERMISSIONS,
    BACKGROUND_LOCATION,
    TEXTS_PERMISSIONS,
    HEALTH_CONNECT,
    INSTALL_SHELL,
    SHELL_PERMISSIONS(isHeldByShell = true),
    SHELL_ALL_FILES(isHeldByShell = true),
    NOTIFICATION_ACCESS(RestrictedGuide.AT_ONCE),
    ACCESSIBILITY(RestrictedGuide.AT_ONCE),
    USAGE_ACCESS(RestrictedGuide.AFTER_A_TRY),
    ;

    val canBeRestricted: Boolean get() = guide != RestrictedGuide.NEVER

    fun shouldGuide(wasTried: Boolean, installSource: InstallSource): Boolean = when (guide) {
        RestrictedGuide.NEVER -> false
        RestrictedGuide.AT_ONCE -> true
        RestrictedGuide.AFTER_A_TRY -> wasTried && installSource != InstallSource.GOOGLE_PLAY
    }

    companion object {
        fun find(name: String?): GrantKind? = entries.firstOrNull { it.name == name }
    }
}
