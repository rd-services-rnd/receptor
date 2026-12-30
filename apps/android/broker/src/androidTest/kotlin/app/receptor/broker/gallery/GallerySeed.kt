package app.receptor.broker.gallery

import app.receptor.broker.BrokerApp
import app.receptor.broker.storage.Prefs
import app.receptor.broker.storage.SqlAuditStore
import app.receptor.broker.storage.SqlOAuthStore
import receptor.core.abilities.AbilityId
import receptor.core.abilities.PermissionRequest
import receptor.core.abilities.PermissionRequestLog
import receptor.core.audit.AuditAction
import receptor.core.audit.AuditActor
import receptor.core.audit.AuditLog
import receptor.core.auth.Connection
import receptor.core.auth.TokenRecord
import receptor.core.net.SitePattern
import receptor.core.net.SitePatternResult
import receptor.core.policy.AgentMode
import receptor.core.policy.AgentRecord
import receptor.core.prefs.StoredKey
import receptor.core.shared.RequestWords

object GallerySeed {
    private const val CONNECTED_AT_MS = 1_705_320_000_000L

    fun save(app: BrokerApp) {
        app.prefs.acceptTerms()
        app.prefs.setupDone = true
        val store = SqlOAuthStore(app.db, app.sandboxes)
        store.putConnection(buildConnection(GalleryAgents.SIGNED_IN, "Example Agent"))
        store.putConnection(buildConnection(GalleryAgents.SIGNED_OUT, "Example Helper"))
        store.putToken(TokenRecord("gallery-token", TokenRecord.Kind.REFRESH, GalleryAgents.SIGNED_IN, resource = "", expiresAt = Long.MAX_VALUE))
        check(app.prefs.saveAgent(GalleryAgents.SIGNED_IN, AgentRecord.build(AgentMode.CAREFUL)))
        check(app.prefs.saveAgent(GalleryAgents.SIGNED_OUT, AgentRecord.build(AgentMode.READ_ONLY)))
        app.allowList.add("Sam Example", "+61491570006")
        app.prefs.saveAllowedSites(listOf("example.com", "*.example.org").map(::parseSite))
        app.prefs.saveBlockedSites(listOf(parseSite("blocked.example.net")))
        app.prefs.setApp(app.packageName, Prefs.AppRule.buildAllowedByOwner(CONNECTED_AT_MS, lastUsedMs = 0))
        app.denyList.hide("com.android.settings")
        listOf(AbilityId.CONTACTS, AbilityId.SENSORS, AbilityId.FILES).forEach {
            app.prefs.setAbility(it, true)
            app.prefs.setAgentAbility(GalleryAgents.SIGNED_IN, it, true)
        }
        GallerySharedFilesSeed.save(app)
        savePermissionRequest(app)
        recordActivity(app)
        app.changed()
    }

    private fun savePermissionRequest(app: BrokerApp) {
        val words = RequestWords.parse("to see which apps you use when you are out")
        val request = PermissionRequest.build(GalleryPermissionRequests.REQUEST, GalleryAgents.SIGNED_IN, setOf(AbilityId.USAGE, AbilityId.LOCATION), words, app.clock.now())
        app.db.save(StoredKey.Fixed.PERMISSION_REQUESTS, PermissionRequestLog(listOf(request)).toStored())
    }

    private fun recordActivity(app: BrokerApp) {
        val audit = AuditLog(SqlAuditStore(app.db)) { CONNECTED_AT_MS }
        audit.record(AuditActor.OWNER, AuditAction.ALLOWLIST_ADD, "Sam Example +61491570006")
        audit.record(AuditActor.OWNER, AuditAction.ABILITY_ON, "Contacts and calendar")
    }

    private fun buildConnection(id: String, name: String) =
        Connection(id, id, name, redirectUri = "https://example.com/callback", grant = id, createdAt = CONNECTED_AT_MS, lastUsedAt = CONNECTED_AT_MS)

    internal fun parseSite(text: String): SitePattern = (SitePattern.parse(text) as SitePatternResult.Valid).pattern
}
