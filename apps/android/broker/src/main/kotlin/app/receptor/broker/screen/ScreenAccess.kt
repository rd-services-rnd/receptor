package app.receptor.broker.screen

import android.accessibilityservice.AccessibilityServiceInfo
import android.view.accessibility.AccessibilityManager
import app.receptor.broker.abilities.Abilities
import app.receptor.broker.apps.AppGate
import app.receptor.broker.approval.ApprovalGuard
import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import app.receptor.broker.risk.OwnScreenGuard
import app.receptor.broker.agents.OwnerPermissions
import app.receptor.broker.risk.ScreenShotGuard
import app.receptor.broker.risk.markSessionUntrustedAndWarn
import app.receptor.broker.apps.requireScreenAccess
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import receptor.core.Exit
import receptor.core.abilities.AbilityId
import receptor.core.abilities.PermissionRequestText
import receptor.core.cli.Call
import receptor.core.cli.Tier
import receptor.core.policy.Sessions
import receptor.core.cli.CommandFailure
import receptor.core.cli.Reason
import receptor.core.cli.Reasons
import receptor.core.modules.ModuleInterface.Standard
import app.receptor.broker.approval.readMessagingAct
import receptor.core.modules.screen.Node
import receptor.core.modules.screen.NodeFlag
import receptor.core.modules.screen.Point
import receptor.core.modules.screen.ScreenRefusal
import receptor.core.modules.screen.ScreenCall
import receptor.core.modules.screen.ScreenReply
import receptor.core.modules.screen.ScreenRequest
import receptor.core.screen.ActTarget

internal class ScreenAccess(private val app: BrokerApp) {
    private val watchLock = Mutex()

    @Volatile
    var frontPackage: String? = null
        private set

    @Volatile
    private var isWatchRegistered = false

    val isWatching: Boolean get() = isWatchRegistered && app.moduleClient.isConnected(Standard.SCREEN)

    fun isEnabled(): Boolean {
        val provider = app.modules.findProvider(Standard.SCREEN.version)?.packageName ?: return false
        val accessibility = app.getSystemService(AccessibilityManager::class.java)
        return accessibility.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK).any {
            it.resolveInfo.serviceInfo.packageName == provider
        }
    }

    fun watchAndroidAccess() {
        val manager = app.getSystemService(AccessibilityManager::class.java)
        manager.addAccessibilityServicesStateChangeListener(app.mainExecutor) { refreshWatch() }
    }

    fun refreshWatch() {
        app.scope.launch {
            watchLock.withLock {
                val provider = app.modules.findEndpoint(Standard.SCREEN)
                isWatchRegistered = false
                frontPackage = null
                if (!canWatchScreen(provider != null, isEnabled())) return@withLock
                val registered = BrokerLog.catchAndRecordFailureRethrowingCancellation("Screen module watch unavailable") {
                    app.moduleClient.call(ScreenCall.WATCH, ScreenRequest.Empty) { reply ->
                        if (reply is ScreenReply.FrontApp && app.modules.findEndpoint(Standard.SCREEN) == provider) {
                            updateFront(reply.packageName)
                            reply.packageName?.let(app.events::foreground)
                        }
                    }
                }
                isWatchRegistered = registered.isSuccess && app.modules.findEndpoint(Standard.SCREEN) == provider
            }
        }
    }

    suspend fun front(): String? {
        if (!isEnabled()) throw Reasons.fail(Reason.ABILITY_OFF, "Android has turned off Receptor's screen access.",
            PermissionRequestText.toAskHint(AbilityId.SCREEN))
        return app.moduleClient.call(ScreenCall.FRONT_APP, ScreenRequest.Empty).value.packageName.also(::updateFront)
    }

    private fun updateFront(packageName: String?) {
        frontPackage = packageName
        app.typedPinMask.handleFront(packageName)
    }

    suspend fun snapshot(call: Call, keyboard: Boolean = false): ScreenFrame = app.pinTyping.holdWhileReading {
        val pkg = front() ?: throw CommandFailure(Exit.RETRY_LATER, "no window to read yet")
        checkScreenAllowed(app, call, pkg, OwnScreenGuard.Use.READ)
        val facts = app.moduleClient.call(ScreenCall.SNAPSHOT, ScreenRequest.Snapshot(pkg, keyboard)).value
        app.sessions.recordScreenSnapshot(call)
        app.recentCodes.seeScreen(facts.nodes.filter { NodeFlag.VISIBLE in it.flags && NodeFlag.PASSWORD !in it.flags }.mapNotNull { it.text ?: it.desc })
        ScreenFrame(pkg, facts)
    }

    suspend fun capture(call: Call): ByteArray = app.pinTyping.holdWhileReading {
        val pkg = ActTarget.requireKnownPackage(front())
        checkScreenAllowed(app, call, pkg, OwnScreenGuard.Use.READ)
        val png = ScreenShotGuard.capture(app.moduleClient, pkg) { ScreenShotGuard.requireNothingHiddenShown(app, call, it) }
        markSessionUntrustedAndWarn(app, call, "the screenshot")
        png
    }

    suspend fun admitSelection(call: Call, selected: Find.Selection, tap: Boolean = true): Find.Selection {
        val frame = selected.frame
        val target = selected.node.takeIf { tap }
        var current = selected
        AppGate.admit(app, call, frame.packageName, target, tap, frame) {
            val fresh = refreshFrame(call, frame)
            current = selected.refresh(fresh)
            if (tap) requireSameAct(call, frame, fresh, target, current.node)
        }
        return current
    }

    suspend fun admitGesture(call: Call, frame: ScreenFrame, point: Point, tap: Boolean) {
        val target = frame.findAt(point).takeIf { tap }
        AppGate.admit(app, call, frame.packageName, target, tap, frame, isMessagingAct = tap) {
            val fresh = refreshFrame(call, frame)
            if (tap) {
                fresh.requirePointTarget(point, target)
                requireSameAct(call, frame, fresh, target, fresh.findAt(point))
            }
        }
    }

    private suspend fun refreshFrame(call: Call, frame: ScreenFrame): ScreenFrame {
        val fresh = snapshot(call)
        fresh.requireSameApp(frame)
        return fresh
    }

    private fun requireSameAct(call: Call, frame: ScreenFrame, fresh: ScreenFrame, before: Node?, after: Node?) {
        val pkg = frame.packageName
        if (readMessagingAct(app, call, pkg, before, frame) != readMessagingAct(app, call, pkg, after, fresh)) {
            throw ScreenRefusal.MOVED.toFailure()
        }
    }

    suspend fun <Q : ScreenRequest> dispatch(call: Call, pkg: String, operation: ScreenCall<Q, ScreenReply.Empty>, args: Q) {
        app.pinTyping.holdWhileActing(pkg, ::front) {
            requireActAllowed(call)
            app.prefs.apps()[pkg].requireScreenAccess(read = false)
            app.moduleClient.call(operation, args)
        }
    }

    fun requireActAllowed(call: Call) {
        ApprovalGuard.requireActAllowed(app, call.caller.connectionId)
        app.policy.findAgentPauseRefusal(call.caller)?.let { throw it }
        if (OwnerPermissions.findAgent(app, call.caller.connectionId)?.settings?.canAct != true) {
            throw Reasons.fail(Reason.READ_ONLY, "This agent has read-only access.")
        }
    }
}

internal fun Sessions.recordScreenSnapshot(call: Call) {
    if (call.command.tier == Tier.READ) recordScreenText(call)
}

internal fun Sessions.recordScreenText(call: Call) = markUntrusted(call.caller.connectionId, "screen text")

internal fun canWatchScreen(hasProvider: Boolean, isEnabled: Boolean) = hasProvider && isEnabled
