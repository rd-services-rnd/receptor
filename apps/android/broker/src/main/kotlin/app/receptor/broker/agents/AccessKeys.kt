package app.receptor.broker.agents

import app.receptor.broker.BrokerApp
import receptor.core.audit.AuditAction
import receptor.core.audit.AuditActor
import receptor.core.auth.AccessKey
import receptor.core.connection.PublicOrigin
import receptor.core.policy.AgentMode

internal object AccessKeys {
    fun create(app: BrokerApp, origin: PublicOrigin, name: String, mode: AgentMode, lifetime: AccessKey.Lifetime): AccessKey? {
        if (!app.features.offers(mode)) return null
        val key = app.auth.createAccessKey(origin, name, mode, lifetime) { create ->
            app.auditedWrites.transaction {
                if (app.prefs.findDirectOrigin() != origin) return@transaction null
                val connection = create()
                OwnerPermissions.createAtSignIn(app, connection, mode, emptySet())
                check(app.prefs.findAgent(connection.id) != null)
                app.audit.record(AuditActor.OWNER, AuditAction.ACCESS_KEY_CREATED, connection.name)
                connection
            }
        } ?: return null
        OwnerPermissions.startSignInSandbox(app, key.connection, mode)
        app.changed()
        return key
    }
}
