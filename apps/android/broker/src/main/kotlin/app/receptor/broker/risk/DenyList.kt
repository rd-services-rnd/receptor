package app.receptor.broker.risk

import app.receptor.broker.storage.Db
import receptor.core.prefs.StoredKey.Fixed
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import receptor.core.ReceptorJson
import receptor.core.prefs.StoredHiddenApps

class DenyList(private val db: Db) {
    fun listHandHidden(): Set<String> = StoredHiddenApps.parsePackages(db.find(Fixed.DENY_LIST))

    fun listHiddenPackages(): Set<String> =
        if (Risks.isOnForCallingAgent(Risks.Switch.FULL_ACCESS)) emptySet() else listHandHidden()

    fun hide(pkg: String) = save(listHandHidden() + pkg)

    fun show(pkg: String) = save(listHandHidden() - pkg)

    fun isDenied(pkg: String?): Boolean = pkg != null && pkg in listHiddenPackages()

    private fun save(packages: Set<String>) =
        db.save(Fixed.DENY_LIST, ReceptorJson.encodeToString(JsonArray.serializer(), JsonArray(packages.sorted().map(::JsonPrimitive))))
}
