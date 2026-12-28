package receptor.core.modules

import receptor.core.features.Feature
import receptor.core.sandbox.SandboxBinder

@ConsistentCopyVisibility
data class ModuleInterface internal constructor(val name: String, val major: Int) {
    val key: String get() = "$name/$major"

    enum class Standard(val nameOnWire: String, val major: Int, val descriptor: String, val feature: Feature) {
        SCREEN("screen", 1, "app.receptor.IScreenModule", Feature.SCREEN_CONTROL),
        SCREEN_PIN("screen.pin", 1, "app.receptor.IPinModule", Feature.PIN_UNLOCK),
        TEXTS("texts", 1, "app.receptor.ITextsModule", Feature.TEXT_MESSAGES),
        PLACES("places", 1, "app.receptor.IPlacesModule", Feature.PLACES),
        CODE("code", 1, SandboxBinder.DESCRIPTOR, Feature.CODE),
        ;

        val version: ModuleInterface get() = ModuleInterface(nameOnWire, major)
    }

    companion object {
        fun find(key: String): ModuleInterface? {
            if (key.length > ModuleDeclarationLimits.MAX_INTERFACE_KEY_CHARS) return null
            if (!ModuleDeclarationLimits.interfacePattern.matches(key)) return null
            val major = key.substringAfter('/').toLongOrNull() ?: return null
            if (major > ModuleDeclarationLimits.MAX_INTERFACE_MAJOR) return null
            return ModuleInterface(key.substringBefore('/'), major.toInt())
        }

        fun findStandard(value: ModuleInterface): Standard? = Standard.entries.firstOrNull { it.version == value }
    }
}
