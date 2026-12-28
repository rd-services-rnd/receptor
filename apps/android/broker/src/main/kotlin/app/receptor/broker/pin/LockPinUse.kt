package app.receptor.broker.pin

import app.receptor.broker.screen.ScreenFrame
import app.receptor.broker.screen.ScreenPinEntry
import receptor.core.apps.SystemPackages
import receptor.core.audit.AuditAction
import receptor.core.cli.Call
import receptor.core.cli.CommandFailure
import receptor.core.cli.Reason
import receptor.core.cli.Reasons
import receptor.core.modules.screen.ScreenRefusal
import receptor.core.screen.UnlockResult

internal class LockPinUse(
    private val entry: ScreenPinEntry,
    private val isConfigured: suspend () -> Boolean,
    private val wake: suspend () -> Unit,
    private val isAllowed: () -> Boolean,
    private val isLocked: () -> Boolean,
    private val revealPad: suspend (Call) -> ScreenFrame,
    private val requireAllowed: suspend (Call) -> Unit,
    private val awaitUnlocked: suspend () -> Boolean,
    private val wakeAndAsk: suspend (Call) -> UnlockResult,
    private val record: (Call, AuditAction, String, String) -> Unit,
    private val recordUse: (Call, String) -> Unit,
) {
    suspend fun unlock(call: Call): UnlockResult {
        if (isLocked() && !isAllowed() && isConfigured()) refusePinUse()
        wake()
        if (!isLocked()) return UnlockResult.ALREADY_UNLOCKED
        if (!isAllowed()) return askWithoutPin(call)
        val frame = revealPad(call)
        if (!isLocked()) return UnlockResult.OWNER_UNLOCKED
        if (!isAllowed()) return askWithoutPin(call)
        val place = when (val found = entry.find(frame)) {
            ScreenPinEntry.Lookup.NoField -> {
                record(call, AuditAction.UNLOCK_NO_PAD, "PIN pad unavailable", "failed")
                if (isConfigured()) throw Reasons.fail(Reason.LOCKED, "The lock-screen PIN pad is unavailable.")
                return wakeAndAsk(call)
            }
            ScreenPinEntry.Lookup.NoPin -> {
                if (isConfigured()) throw Reasons.fail(Reason.NO_PIN, "Move the saved lock-screen PIN to PIN Unlock in Receptor settings.")
                return wakeAndAsk(call)
            }
            is ScreenPinEntry.Lookup.Found -> found
        }
        try {
            entry.type(SystemPackages.SYSTEM_UI, place, requireAllowed = { requireAllowed(call) })
            if (!awaitUnlocked()) throw Reasons.fail(Reason.FAILED, "Typing the PIN didn't unlock the phone.",
                "Ask the owner to unlock the phone.")
        } catch (failure: CommandFailure) {
            record(call, AuditAction.UNLOCK_FAILED, "typing the PIN didn't unlock the phone, allowed any time", "failed")
            throw failure
        }
        recordUse(call, "unlocked the phone, allowed any time")
        return UnlockResult.TYPED_PIN
    }

    private suspend fun askWithoutPin(call: Call): UnlockResult {
        if (isConfigured()) refusePinUse()
        return wakeAndAsk(call)
    }

    private fun refusePinUse(): Nothing = throw Reasons.fail(
        Reason.LOCKED, "PIN unlock is set up, but this agent can't use it.",
        "That needs Full access, or Custom with \"Unlock with your PIN\" on. Ask the owner to unlock the phone.",
    )
}
