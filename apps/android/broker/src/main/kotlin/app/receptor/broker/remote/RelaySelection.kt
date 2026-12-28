package app.receptor.broker.remote

import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import app.receptor.broker.BuildConfig
import app.receptor.broker.remote.BrokerNarrowingDoors
import app.receptor.broker.remote.DbRemoteSeqStore
import app.receptor.broker.remote.RemoteNarrowings
import receptor.core.audit.AuditAction
import receptor.core.audit.AuditActor
import receptor.core.connection.HostedKind
import receptor.core.connection.RelayChoice
import receptor.core.connection.RelayProposal
import receptor.core.gateway.GatewaySignIn
import receptor.core.remote.RelayPhoneId
import receptor.core.remote.SignedNarrowing

class RelaySelection(private val app: BrokerApp) {
    @Volatile var current = app.prefs.parseRelayChoice()
        private set

    @Synchronized
    fun verifyAndApply(phone: RelayPhoneId, signed: SignedNarrowing) =
        RemoteNarrowings(
            current.signingKey,
            DbRemoteSeqStore(app.db, BrokerLog::recordFailure, current.sequenceKey),
            BrokerNarrowingDoors(app),
            BrokerLog::recordFailure,
        ).verifyAndApply(phone, signed)

    fun canChange(): Boolean = !app.access.isPaused() && !app.shell.isHostedGiveUpPending &&
        app.prefs.parseHostedKind() == HostedKind.Off && app.prefs.hostedUrl.isBlank() && app.shell.status().hostedUrl == null

    @Synchronized
    fun select(expected: RelayChoice, proposal: RelayProposal?): Boolean {
        if (current !== expected || !canChange()) return false
        if (proposal != null && app.prefs.findDirectOrigin() == proposal.origin) return false
        val next = proposal?.choice ?: RelayChoice.parseStored(null, BuildConfig.RELAY_NARROW_KEY, BrokerLog::recordFailure)
        app.auditedWrites.transaction {
            app.prefs.gatewayAccount = null
            app.prefs.gatewaySignIn = GatewaySignIn.None
            app.prefs.saveRelayChoice(proposal)
            app.audit.record(AuditActor.OWNER, AuditAction.GATEWAY_SIGN_IN, next.controlHost, SELECTED)
        }
        current = next
        app.changed()
        return true
    }

    companion object {
        const val SELECTED = "server_selected"
    }
}
