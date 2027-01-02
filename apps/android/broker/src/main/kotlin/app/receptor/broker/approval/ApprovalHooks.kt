package app.receptor.broker.approval

import android.content.Context
import app.receptor.broker.approval.ApprovalGuard
import app.receptor.broker.approval.ApprovalKey
import app.receptor.broker.approval.Approvals
import app.receptor.broker.BrokerApp
import app.receptor.broker.notify.BrokerNotifications
import app.receptor.broker.agents.OwnerPermissions
import app.receptor.broker.storage.Prefs
import app.receptor.broker.risk.SiteRules
import receptor.core.connection.RelayChoice
import receptor.core.abilities.AbilityId
import receptor.core.audit.AuditAction
import receptor.core.auth.Connection
import receptor.core.auth.PendingAuthorization
import receptor.core.auth.SignInTargets
import receptor.core.auth.SignInTarget
import receptor.core.net.SitePattern
import receptor.core.policy.AgentMode
import receptor.core.policy.Policy

internal class ApprovalHooks(
    val endCamera: () -> Unit = {},
    val signInTimeoutMs: Long = Approvals.SIGN_IN_TIMEOUT_MS,
    val confirmTimeoutMs: Long = Policy.ASK_TIMEOUT_MS,
    val nowMs: () -> Long,
    val nextToken: () -> String,
    val ownerName: () -> String,
    val getString: (Int, List<Any>) -> String,
    val isAgentPaused: (String) -> Boolean,
    val withAgentPauseLock: (block: () -> Unit) -> Unit,
    val isReceptorPaused: () -> Boolean,
    val isScreenShowing: () -> Boolean,
    val verifySignature: (ByteArray, ByteArray) -> Boolean,
    val notifyRequest: (Approvals.Request) -> Unit,
    val clearRequest: (String) -> Unit,
    val notifyMissed: (Approvals.Request) -> Unit,
    val onChanged: () -> Unit,
    val pauseReceptor: (String) -> Unit,
    val auditRecord: (actor: String, action: AuditAction, detail: String, outcome: String) -> Unit,
    val recordMissedNotice: (Approvals.Request) -> Unit,
    val markCallAsked: (callId: String) -> Unit,
    val decideSignIn: (
        pendingId: String,
        approved: Boolean,
        name: String,
        via: String,
        target: SignInTarget,
        saveOwnerChoices: (Connection) -> Unit,
    ) -> Connection?,
    val saveAtSignIn: (Connection, AgentMode, excluded: Set<AbilityId>, included: Set<AbilityId>) -> Unit,
    val recordSignInExclusions: (Connection, Set<AbilityId>) -> Unit,
    val applySandboxModes: () -> Unit,
    val startSignInSandbox: (Connection, AgentMode) -> Unit,
    val findSignInOffer: () -> SignInOffer?,
    val findRetry: (PendingAuthorization) -> SignInRetry?,
    val turnOnAtSignIn: (Connection, SignInOffer) -> Unit,
    val signInChoices: (pending: receptor.core.auth.PendingAuthorization) -> List<OwnerPermissions.Agent>,
    val existingConnectionNames: () -> Set<String>,
    val receptorAddressHosts: () -> Set<String>,
    val setAppRule: (String, Prefs.AppRule) -> Unit,
    val blockSiteRule: (SitePattern) -> Unit,
) {
    companion object {
        fun forBroker(context: Context, signInTimeoutMs: Long = Approvals.SIGN_IN_TIMEOUT_MS): ApprovalHooks {
            val app by lazy { BrokerApp.of(context) }
            return ApprovalHooks(
                endCamera = { app.camera.end() },
                signInTimeoutMs = signInTimeoutMs,
                nowMs = System::currentTimeMillis,
                nextToken = { app.ids.token(12) },
                ownerName = { app.prefs.ownerName },
                getString = { id, args -> context.getString(id, *args.toTypedArray()) },
                isAgentPaused = { app.agentPauses.isPaused(it) },
                withAgentPauseLock = { block -> synchronized(app.agentPauses) { block() } },
                isReceptorPaused = { app.access.isPaused() },
                isScreenShowing = { ApprovalGuard.showing },
                verifySignature = ApprovalKey::verify,
                notifyRequest = { BrokerNotifications.request(context, it) },
                clearRequest = { BrokerNotifications.clearRequest(context, it) },
                notifyMissed = { BrokerNotifications.missed(context, it) },
                onChanged = { app.changed() },
                pauseReceptor = { app.pause(it) },
                auditRecord = { actor, action, detail, outcome -> app.audit.record(actor, action, detail, outcome) },
                recordMissedNotice = { app.notices.missed(it.connectionId, it.act, it.createdAt) },
                markCallAsked = { app.calls.asked(it) },
                decideSignIn = { id, approved, name, via, target, save ->
                    app.auth.decide(id, approved, name = name, via = via, target = target, saveOwnerChoices = save)
                },
                saveAtSignIn = { conn, mode, excluded, included -> OwnerPermissions.saveAtSignIn(app, conn, mode, excluded, included) },
                recordSignInExclusions = { conn, excluded -> OwnerPermissions.recordSignInExclusions(app, conn, excluded) },
                applySandboxModes = { app.sandboxes.applyModes() },
                startSignInSandbox = { conn, mode -> OwnerPermissions.startSignInSandbox(app, conn, mode) },
                findSignInOffer = { SignInOffer.find(app) },
                findRetry = { SignInRetry.find(app, it) },
                turnOnAtSignIn = { conn, offer -> OwnerPermissions.turnOnAtSignIn(app, conn, offer.ability, offer.items) },
                signInChoices = { pending ->
                    val choices = pending.reconnect?.let(::listOf) ?: if (pending.addition != null) emptyList()
                        else SignInTargets.list(pending.clientName, app.auth.connections(), app.auth::isSignedIn)
                    choices
                        .mapNotNull { c -> OwnerPermissions.findAgent(app, c.id)?.let { OwnerPermissions.Agent(c, it) } }
                },
                existingConnectionNames = { app.auth.connections().map { it.name }.toSet() },
                receptorAddressHosts = {
                    listOfNotNull(RelayChoice.RECEPTOR_GATEWAY, app.prefs.gatewayUrl, app.prefs.hostedUrl, app.runtimeHeartbeat?.hostedUrl)
                        .filter { it.isNotBlank() }
                        .mapNotNull { Approvals.hostOf(it)?.lowercase() }
                        .toSet()
                },
                setAppRule = { pkg, rule -> app.prefs.setApp(pkg, rule) },
                blockSiteRule = { SiteRules.block(app, it) },
            )
        }
    }
}
