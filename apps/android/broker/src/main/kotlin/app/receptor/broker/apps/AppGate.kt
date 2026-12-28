package app.receptor.broker.apps

import app.receptor.broker.approval.ApprovalGuard
import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import app.receptor.broker.abilities.Abilities
import app.receptor.broker.agents.OwnerPermissions
import app.receptor.broker.health.HealthConnectGuard
import app.receptor.broker.pin.Unlock
import app.receptor.broker.risk.OwnScreenGuard
import app.receptor.broker.risk.Risks
import app.receptor.broker.screen.ScreenFrame
import app.receptor.broker.screen.checkScreenAllowed
import app.receptor.broker.storage.Prefs
import receptor.core.apps.AppLabels.Fallback
import receptor.core.cli.Reason
import android.content.Intent
import android.content.pm.PackageManager
import app.receptor.broker.approval.readMessagingAct
import receptor.core.apps.SystemPackages
import receptor.core.cli.Call
import receptor.core.cli.Description
import receptor.core.cli.Reasons
import receptor.core.cli.UnavailableCause
import receptor.core.features.Feature
import receptor.core.modules.screen.Node
import receptor.core.modules.screen.ScreenRefusal
import receptor.core.policy.Answer
import receptor.core.policy.MessagingGate
import receptor.core.policy.Policy

private const val REQUEST_DISMISSAL_MS = 300L

object AppGate {
    private const val WAIT_MS = 60_000L

    val feature = Feature.SCREEN_CONTROL

    fun isOffered(app: BrokerApp): Boolean = app.features.has(feature)

    private fun isSystemSurface(app: BrokerApp, pkg: String): Boolean = pkg in SystemPackages.SYSTEM_SURFACES || pkg == findHomePackage(app)

    fun findHomePackage(app: BrokerApp): String? =
        app.packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName


    suspend fun awaitNoRequests(app: BrokerApp, connectionId: String, answered: Boolean = false): Boolean {
        if (!app.approvals.anyWaiting() && !ApprovalGuard.showing) {
            if (answered) kotlinx.coroutines.delay(REQUEST_DISMISSAL_MS)
            return answered
        }
        if (Risks.isOnForCallingAgent(Risks.Switch.SELF_APPROVE)) {
            ApprovalGuard.requireActAllowed(app, connectionId)
            return answered
        }
        if (!app.approvals.awaitNoWaitingRequestsBeforeActing(WAIT_MS)) {
            throw Reasons.fail(Reason.BUSY, "${app.prefs.ownerName} is being asked something on the phone, and this step ran out of time waiting.", "Try again in a moment.")
        }
        kotlinx.coroutines.delay(REQUEST_DISMISSAL_MS)
        return true
    }

    internal suspend fun completeAdmission(waited: Boolean, revalidate: suspend () -> Unit, recordUse: suspend () -> Unit) {
        if (waited) revalidate()
        recordUse()
    }

    internal suspend fun admit(
        app: BrokerApp, call: Call, pkg: String?, target: Node? = null, tap: Boolean = target != null,
        frame: ScreenFrame? = null, isMessagingAct: Boolean = call.command.isMessagingAct(call), revalidate: suspend () -> Unit = {},
    ) {
        val waited = awaitNoRequests(app, call.caller.connectionId)
        app.policy.findAgentPauseRefusal(call.caller)?.let { throw it }
        val owner = app.prefs.ownerName
        if (pkg == null) throw Reasons.fail(Reason.UNAVAILABLE, UnavailableCause.FRONT_APP_UNKNOWN.message, "Run `receptor screen app` and try again.")
        call.recordAdmittedPackage(pkg)
        checkScreenAllowed(app, call, pkg, OwnScreenGuard.Use.ACT)
        if (frame != null) app.prefs.apps()[pkg].requireScreenAccess(read = false)
        suspend fun finish(answered: Boolean = false, risk: Risks.Switch? = null) {
            completeAdmission(waited || answered, revalidate) {
                if (risk != null) Risks.recordUse(app, call.caller.connectionId, risk, "acted in ${app.labels.readOrUsePackageName(pkg, Fallback.HEALTH_CONNECT)}")
                touch(app, call, pkg, frame)
            }
        }
        if (OwnScreenGuard.isOwnScreen(pkg, app.modules::hasApproval)) return finish()
        if (pkg in SystemPackages.HEALTH_CONNECT) {
            val healthConnectInFront = frame?.packageName in SystemPackages.HEALTH_CONNECT
            if ((healthConnectInFront || tap) && !Risks.isOnForCallingAgent(Risks.Switch.PERMISSIONS)) {
                HealthConnectGuard.findRefusal(frame, target, tap)?.let { throw it.toFailure(owner) }
            }
        }
        val risk = if (pkg in SystemPackages.PERMISSION_CONTROLLERS) Risks.Switch.PERMISSIONS else Risks.Switch.SETTINGS
        if (pkg in SystemPackages.NEVER_TOUCH && pkg != SystemPackages.SYSTEM_UI && Risks.isOnForCallingAgent(risk)) {
            return finish(risk = risk)
        }
        if (pkg in SystemPackages.NEVER_TOUCH) {
            throw Reasons.fail(Reason.NEVER, "Acting in ${app.labels.readOrUsePackageName(pkg, Fallback.HEALTH_CONNECT)} (settings, permissions, installs, accounts) is never allowed, whatever $owner says.", "Don't look for another way to do it.")
        }
        if (isSystemSurface(app, pkg)) {
            throw Reasons.fail(Reason.NEVER, "The home screen, notification shade and share sheet aren't for tapping.",
                "With Receptor Screen enabled, use `receptor app launch <package>` for an app or `receptor app open <uri>` for a link.")
        }
        if (Risks.isOnForCallingAgent(Risks.Switch.FULL_ACCESS)) {
            return finish(requireMessagingActAllowed(app, call, pkg, target, frame, isMessagingAct), Risks.Switch.FULL_ACCESS)
        }
        val rule = app.prefs.apps()[pkg]
        when {
            OwnerPermissions.findAgent(app, call.caller.connectionId)?.settings?.canUseAnyApp == true || rule?.allowed == true -> {
                return finish(requireMessagingActAllowed(app, call, pkg, target, frame, isMessagingAct))
            }
            rule != null -> throw notAllowed(app, pkg)
        }
        askToWorkInApp(app, call, pkg)
        if (frame != null) app.prefs.apps()[pkg].requireScreenAccess(read = false)
        requireMessagingActAllowed(app, call, pkg, target, frame, isMessagingAct)
        finish(answered = true)
    }

    internal suspend fun admitSystemKey(app: BrokerApp, call: Call, pkg: String) {
        awaitNoRequests(app, call.caller.connectionId)
        app.policy.findAgentPauseRefusal(call.caller)?.let { throw it }
        app.prefs.apps()[pkg].requireScreenAccess(read = false)
        app.actingPill.show(call.caller.connectionId, pkg)
    }

    internal fun admitSavedUnlock(app: BrokerApp, call: Call) {
        if (!Unlock.isLocked(app)) throw ScreenRefusal.MOVED.toFailure()
        app.screen.requireActAllowed(call)
        if (!Risks.isOnForCallingAgent(Risks.Switch.UNLOCK_PIN)) throw Reasons.fail(Reason.LOCKED, "The phone is locked.")
    }

    private suspend fun requireMessagingActAllowed(
        app: BrokerApp, call: Call, pkg: String, target: Node?, frame: ScreenFrame?, isMessagingAct: Boolean,
    ): Boolean {
        var asked = false
        val actedPkg = MessagingGate.toActedPackage(pkg, frame?.keyboardPackage, frame?.packageName)
        app.policy.admitMessagingAct(call, app.prefs.apps()[actedPkg]?.canActWithoutAsking != false, isMessagingAct) {
            asked = true
            readMessagingAct(app, call, actedPkg, target.takeIf { actedPkg == pkg }, frame)
        }?.let { throw it }
        return awaitNoRequests(app, call.caller.connectionId, answered = asked)
    }

    private suspend fun askToWorkInApp(app: BrokerApp, call: Call, pkg: String) {
        val owner = app.prefs.ownerName
        val d = BrokerLog.catchAndRecordFailure("App admission description failed") { call.command.describe(call) }.getOrNull()
        val session = app.sessions.of(call.caller.connectionId)
        val readsShown = session.untrustedReads
        val warning = session.buildWarning(call.caller.clientName)
        val answer = app.policy.askWithinLimit(call.caller.connectionId, Answer::isMiss) {
            app.approvals.workInApp(call.caller.connectionId, call.caller.clientName, pkg, app.labels.readOrUsePackageName(pkg, Fallback.HEALTH_CONNECT),
                Policy.commandLine(call), d ?: Description("Open ${app.labels.readOrUsePackageName(pkg, Fallback.HEALTH_CONNECT)}"), warning, call.caller.callId)
        }
        app.policy.findAgentPauseRefusal(call.caller)?.let { throw it }
        when (answer) {
            Answer.APPROVED -> {
                session.markSeenUpTo(readsShown)
                awaitNoRequests(app, call.caller.connectionId, answered = true)
            }
            Answer.DECLINED -> throw notAllowed(app, pkg)
            Answer.PAUSED -> throw Reasons.fail(Reason.PAUSED, "$owner paused Receptor on the phone.", "Nothing will work until they resume it in the Receptor app.")
            Answer.NO_ANSWER -> throw Reasons.fail(Reason.NO_ANSWER, "$owner didn't answer on the phone within 2 minutes. Nothing was done.",
                "Tell $owner you asked, and try once more when they say they're ready.")
        }
    }

    private suspend fun touch(app: BrokerApp, call: Call, pkg: String, frame: ScreenFrame?) {
        if (frame != null) app.actingPill.show(call.caller.connectionId, pkg)
        app.db.transaction {
            Prefs.AppRule.buildAfterUse(app.prefs.apps()[pkg], System.currentTimeMillis())?.let { app.prefs.setApp(pkg, it) }
        }
    }

    internal fun requirePlaybackAllowed(app: BrokerApp, pkg: String) {
        val rule = app.prefs.apps()[pkg] ?: return
        if (!rule.allowed || !rule.canAct) throw notAllowed(app, pkg)
    }

    private fun notAllowed(app: BrokerApp, pkg: String) = Reasons.fail(Reason.APP_NOT_ALLOWED,
        "${app.prefs.ownerName} hasn't allowed agents to work in ${app.labels.readOrUsePackageName(pkg, Fallback.HEALTH_CONNECT)}.",
        "They can allow it in Receptor, under Abilities, Screen. Don't look for another way in.")

    fun checkIntent(app: BrokerApp, intent: Intent) {
        val action = intent.action.orEmpty()
        val scheme = intent.data?.scheme.orEmpty()
        val calls = action in setOf(Intent.ACTION_CALL, "android.intent.action.CALL_PRIVILEGED", "android.intent.action.CALL_EMERGENCY") ||
            (action != Intent.ACTION_VIEW && action != Intent.ACTION_DIAL && scheme == "tel")
        if (calls) throw Reasons.fail(Reason.NEVER, "Calling by intent is never allowed, whatever ${app.prefs.ownerName} says.",
            "Calling goes through `receptor call dial`, which may ask ${app.prefs.ownerName} first (their setting).")
    }

    fun target(app: BrokerApp, intent: Intent): String? =
        intent.component?.packageName ?: intent.`package`
            ?: app.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
                ?.takeIf { it != SystemPackages.ANDROID }
}
