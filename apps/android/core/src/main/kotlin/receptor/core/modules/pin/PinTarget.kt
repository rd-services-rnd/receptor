package receptor.core.modules.pin

import receptor.core.apps.SystemPackages
import receptor.core.modules.ModulePackageName

object PinTarget {
    const val LOCK_SCREEN = "lock_screen"

    fun isApp(target: String): Boolean = target != LOCK_SCREEN && target != SystemPackages.SYSTEM_UI && ModulePackageName.isValid(target)

    fun isValid(target: String): Boolean = target == LOCK_SCREEN || isApp(target)

    fun fromPackage(packageName: String): String = if (packageName == SystemPackages.SYSTEM_UI) LOCK_SCREEN else packageName
}
