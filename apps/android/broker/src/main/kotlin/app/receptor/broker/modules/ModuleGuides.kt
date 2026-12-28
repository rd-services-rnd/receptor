package app.receptor.broker.modules

import app.receptor.broker.abilities.Abilities
import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import app.receptor.broker.phone.PlacesAccess
import app.receptor.broker.agents.OwnerPermissions
import app.receptor.broker.modules.InstalledModules
import android.Manifest
import android.content.pm.PackageManager
import receptor.core.abilities.AbilityId
import receptor.core.modules.ModuleInterface.Standard
import receptor.core.policy.AgentSettings
import receptor.core.skills.Guide
import receptor.core.wire.Wire

internal enum class ReviewedGuide(val topic: String, val provider: String, val standard: Standard) {
    SCREEN("screen", "app.receptor.module.screen", Standard.SCREEN),
    PIN("pin", "app.receptor.module.pin", Standard.SCREEN_PIN),
    TEXTS("texts", "app.receptor.module.sms", Standard.TEXTS),
    PLACES("places", "app.receptor.module.places", Standard.PLACES),
    CODE("code", Wire.FRONT_SHELL_PACKAGE, Standard.CODE);

    fun canRead(settings: AgentSettings, access: GuideAccess): Boolean = when (this) {
        SCREEN -> access.screen
        PIN -> access.screen && settings.canAct
        TEXTS -> access.readTexts || settings.canAct && access.sendTexts
        PLACES -> access.places
        CODE -> settings.code.runsCode && access.sandbox
    }

    fun hasLocationAccess(pm: PackageManager): Boolean =
        pm.checkPermission(Manifest.permission.ACCESS_FINE_LOCATION, provider) == PackageManager.PERMISSION_GRANTED &&
            pm.checkPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION, provider) == PackageManager.PERMISSION_GRANTED

    fun find(app: BrokerApp): Guide? {
        val pm = app.packageManager
        return BrokerLog.catchAndRecordFailure("Module guide unavailable") {
            findVerified(app.modules, { pm.checkSignatures(app.packageName, provider) == PackageManager.SIGNATURE_MATCH }) { limit ->
                val assets = pm.getResourcesForApplication(provider).assets
                assets.open(Guide.asset(topic)).use { it.readNBytes(limit) }
            }
        }.getOrNull()
    }

    fun findVerified(modules: InstalledModules, isTrusted: () -> Boolean, read: (Int) -> ByteArray): Guide? {
        val key = standard.version
        val candidate = modules.findProvider(key) ?: return null
        if (candidate.packageName != provider || !modules.isCurrentProvider(candidate, key) || !isTrusted()) return null
        val declared = candidate.parsed?.guides?.singleOrNull { it.topic == topic && it.target == key } ?: return null
        val bytes = read(declared.size + 1)
        if (bytes.size != declared.size) return null
        val file = Guide.parse(topic, bytes)
        return file.takeIf { declared.matches(it) && modules.isCurrentProvider(candidate, key) }
    }
}

internal data class GuideAccess(val screen: Boolean, val readTexts: Boolean, val sendTexts: Boolean, val sandbox: Boolean, val places: Boolean) {
    companion object {
        fun listFiles(app: BrokerApp, connectionId: String): List<Guide> {
            val settings = OwnerPermissions.findAgent(app, connectionId)?.settings ?: return emptyList()
            if (app.access.isPaused() || app.agentPauses.isPaused(connectionId)) return emptyList()
            val chosen = Abilities.listChosenForAgent(app, connectionId)
            val messages = AbilityId.MESSAGES in chosen
            val held = app.texts.listHeldPermissions()
            val slot = app.sandboxStore.find(connectionId)?.slot
            val access = GuideAccess(
                AbilityId.SCREEN in chosen && app.screen.isEnabled(),
                messages && Manifest.permission.READ_SMS in held,
                messages && Manifest.permission.SEND_SMS in held,
                slot != null && connectionId in app.sandboxes.listCurrent(slot),
                AbilityId.LOCATION in chosen && PlacesAccess.hasAccess(app),
            )
            val files = mutableListOf<Guide>()
            for (guide in ReviewedGuide.entries) {
                if (!guide.canRead(settings, access)) continue
                if (guide == ReviewedGuide.PIN && files.none { it.topic == ReviewedGuide.SCREEN.topic }) continue
                guide.find(app)?.let(files::add)
            }
            return files
        }
    }
}
