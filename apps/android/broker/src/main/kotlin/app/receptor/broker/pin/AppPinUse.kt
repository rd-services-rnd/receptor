package app.receptor.broker.pin

import app.receptor.broker.screen.ScreenFrame
import app.receptor.broker.screen.ScreenPinEntry
import receptor.core.audit.AuditAction
import receptor.core.cli.Call
import receptor.core.cli.CommandFailure
import receptor.core.cli.Reason
import receptor.core.cli.Reasons
import receptor.core.modules.pin.PinRefusal
import receptor.core.modules.screen.ScreenRefusal

internal class AppPinUse(
    private val entry: ScreenPinEntry,
    private val readScreen: suspend (Call) -> ScreenFrame,
    private val readLabel: (String) -> String,
    private val admit: suspend (Call, ScreenFrame) -> Unit,
    private val ask: suspend (Call, String, String) -> CommandFailure?,
    private val awaitApprovalScreen: suspend (Call) -> Unit,
    private val requireAllowed: suspend (Call, String) -> Unit,
    private val record: (Call, AuditAction, String, String) -> Unit,
) {
    suspend fun type(call: Call): String {
        val frame = readScreen(call)
        val pkg = frame.packageName
        val app = readLabel(pkg)
        admit(call, frame)
        val shown = findPlace(call, frame, app)
        val place = if (shown.reply.ask) findPlaceAfterApproval(call, pkg, shown, app) else shown
        val allowed = if (shown.reply.ask) "approved with fingerprint" else "allowed any time"
        try {
            entry.type(pkg, place, requireAllowed = { requireAllowed(call, pkg) })
        } catch (failure: CommandFailure) {
            record(call, AuditAction.APP_PIN_NO_PAD, "$app, $allowed", "failed")
            throw failure
        }
        record(call, AuditAction.APP_PIN_USED, "typed the saved PIN into $app, $allowed", "ok")
        return pkg
    }

    private suspend fun findPlace(call: Call, frame: ScreenFrame, app: String): ScreenPinEntry.Lookup.Found =
        when (val found = entry.find(frame)) {
            ScreenPinEntry.Lookup.NoField -> {
                record(call, AuditAction.APP_PIN_NO_PAD, app, "refused")
                throw Reasons.fail(Reason.NOT_PASSWORD_FIELD, "Receptor types a saved PIN only into a password field, and $app isn't showing one.",
                    "Open the PIN field in $app and try once more.")
            }
            ScreenPinEntry.Lookup.NoPin -> throw Reasons.fail(Reason.NO_PIN, "There is no saved PIN for $app.", "Ask the owner to save it in PIN Unlock.")
            is ScreenPinEntry.Lookup.Found -> found
        }

    private suspend fun findPlaceAfterApproval(call: Call, pkg: String, shown: ScreenPinEntry.Lookup.Found, app: String): ScreenPinEntry.Lookup.Found {
        ask(call, shown.reply.label, app)?.let { throw it }
        awaitApprovalScreen(call)
        val frame = readScreen(call)
        if (frame.packageName != pkg) throw ScreenRefusal.MOVED.toFailure()
        val place = findPlace(call, frame, app)
        if (place.provider != shown.provider) throw PinRefusal.UNAVAILABLE.toFailure()
        if (place.reply.label != shown.reply.label) throw ScreenRefusal.MOVED.toFailure()
        return place
    }
}
