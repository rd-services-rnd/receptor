package app.receptor.broker.pin

import app.receptor.broker.apps.AppGate
import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import app.receptor.broker.screen.ScreenFrame
import kotlinx.coroutines.delay
import receptor.core.apps.SystemPackages
import receptor.core.audit.AuditAction
import receptor.core.cli.Call
import receptor.core.cli.CommandFailure
import receptor.core.modules.screen.Point
import receptor.core.modules.screen.ScreenCall
import receptor.core.modules.screen.ScreenRequest
import receptor.core.modules.pin.PinPlacement
import receptor.core.screen.UnlockSwipe

internal object LockPinPad {
    suspend fun reveal(app: BrokerApp, call: Call): ScreenFrame = app.pinTyping.holdWhileReading {
        val pkg = SystemPackages.SYSTEM_UI
        val entry = app.screenPinEntry
        var frame = entry.snapshot(pkg)
        if (frame.nodes.any(PinPlacement::isLockField)) return@holdWhileReading frame
        val display = app.resources.displayMetrics
        val paths = UnlockSwipe.listPathsAvoidingFingerprintSensor(display.widthPixels, display.heightPixels)
        for (path in paths) {
            AppGate.admitSavedUnlock(app, call)
            val points = listOf(Point(path.xPx.toInt(), path.fromYPx.toInt()), Point(path.xPx.toInt(), path.toYPx.toInt()))
            app.moduleClient.call(ScreenCall.GESTURE, ScreenRequest.Gesture(pkg, points, path.durationMs.toInt()))
            repeat(PIN_PAD_POLLS) {
                delay(PIN_PAD_POLL_MS)
                try {
                    frame = entry.snapshot(pkg)
                } catch (failure: CommandFailure) {
                    if (Unlock.isLocked(app)) throw failure
                    BrokerLog.recordFailure("The phone unlocked while showing its PIN pad")
                    return@holdWhileReading frame
                }
                if (frame.nodes.any(PinPlacement::isLockField)) {
                    app.audit.record(call.caller.connectionId, AuditAction.UNLOCK_SWIPE, "showed the lock-screen PIN pad")
                    return@holdWhileReading frame
                }
            }
        }
        app.audit.record(call.caller.connectionId, AuditAction.UNLOCK_SWIPE, "could not show the lock-screen PIN pad", "failed")
        frame
    }

    private const val PIN_PAD_POLLS = 8
    private const val PIN_PAD_POLL_MS = 200L
}
