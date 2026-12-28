package receptor.core.modules.screen

import receptor.core.apps.SystemPackages

class ScreenPinMask(private val ownPackage: String) {
    private val typed = mutableMapOf<String, Field>()
    private var maskedApp: String? = null

    @Synchronized
    fun save(packageName: String, field: Field) {
        if (packageName == SystemPackages.SYSTEM_UI) return
        typed[packageName] = field
        maskedApp = packageName
    }

    @Synchronized
    fun handleFront(packageName: String?) {
        if (packageName != null && packageName != ownPackage && packageName != SystemPackages.SYSTEM_UI && packageName != maskedApp) {
            maskedApp = null
        }
    }

    @Synchronized
    fun isMasked(packageName: String?, field: Field): Boolean =
        packageName != null && (packageName == maskedApp || typed[packageName]?.matches(field) == true)

    @Synchronized
    fun hasMaskedFields(window: Window): Boolean {
        val pkg = window.packageName ?: return false
        if (pkg == maskedApp) return true
        val field = typed[pkg] ?: return false
        return window.fields?.any(field::matches) ?: true
    }
}
