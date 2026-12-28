package app.receptor.broker.remote

import app.receptor.broker.BrokerApp
import app.receptor.broker.approval.Approvals
import receptor.core.connection.RelayChoice
import receptor.core.audit.AuditAction
import receptor.core.audit.AuditActor
import receptor.core.connection.PublicOrigin

internal object WebAddresses {
    fun save(app: BrokerApp, previous: PublicOrigin?, next: PublicOrigin?) {
        if (next == previous || next?.base == RelayChoice.RECEPTOR_GATEWAY || next?.base == app.relayChoice.gateway) return
        val ended = mutableListOf<receptor.core.auth.Connection>()
        val pending = app.auth.changeWebAddress { signOut ->
            app.auditedWrites.transaction {
                if (app.prefs.findDirectOrigin() != previous) return@transaction
                ended += signOut()
                app.prefs.saveDirectOrigin(next)
                val action = if (next == null) AuditAction.WEB_ADDRESS_REMOVED else AuditAction.WEB_ADDRESS_SET
                app.audit.record(AuditActor.OWNER, action, requireNotNull(next ?: previous).host)
            }
        }
        pending.forEach { app.approvals.answer(it, Approvals.Reply(false)) }
        ended.forEach(app.agentPauses::endForSignOut)
        app.shell.reload()
        app.changed()
    }
}
