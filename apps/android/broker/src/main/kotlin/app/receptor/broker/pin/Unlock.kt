package app.receptor.broker.pin

import app.receptor.broker.apps.AppGate
import app.receptor.broker.BrokerApp
import app.receptor.broker.risk.Risks
import app.receptor.broker.notify.BrokerNotifications
import receptor.core.notifications.UnlockNotice
import receptor.core.audit.AuditAction
import receptor.core.audit.AuditActor
import receptor.core.cli.Reason
import receptor.core.prefs.StoredKey.Fixed
import android.app.KeyguardManager
import android.os.PowerManager
import kotlinx.coroutines.delay
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.Exit
import receptor.core.cli.Call
import receptor.core.cli.Command
import receptor.core.cli.Description
import receptor.core.cli.Reasons
import receptor.core.cli.Tier
import receptor.core.screen.UnlockResult
import receptor.core.prefs.StoredSwitch
import receptor.core.features.Feature
import receptor.core.modules.pin.PinRefusal
import receptor.core.modules.pin.PinTarget
import receptor.core.modules.pin.SavedPinList

object Unlock {
    private const val WAKE_LOCK_MS = 10_000L
    private const val SETTLE_AFTER_WAKE_MS = 400L
    private const val LOCK_POLL_MS = 300L
    private const val TYPED_PIN_UNLOCK_WAIT_MS = 4_000L

    fun isLocked(app: BrokerApp): Boolean = app.getSystemService(KeyguardManager::class.java).isKeyguardLocked

    fun shouldWakeAndAsk(app: BrokerApp): Boolean = StoredSwitch.parse(app.db.find(Fixed.WAKE_AND_ASK)).isNotOff
    fun setWakeAndAsk(app: BrokerApp, on: Boolean) {
        app.db.save(Fixed.WAKE_AND_ASK, if (on) "1" else "0")
        app.audit.record(AuditActor.OWNER, AuditAction.SETTINGS_WAKE_AND_ASK, if (on) "on" else "off")
        app.changed()
    }

    fun deletePinStoredByBaseApp(app: BrokerApp, actor: String): Boolean {
        if (app.db.find(Fixed.UNLOCK_PIN).isNullOrEmpty()) return false
        app.db.save(Fixed.UNLOCK_PIN, "")
        app.audit.record(actor, AuditAction.UNLOCK_PIN_FORGOTTEN, "PIN deleted")
        app.changed()
        return true
    }

    @Suppress("DEPRECATION")
    fun wake(app: BrokerApp) {
        val pm = app.getSystemService(PowerManager::class.java)
        if (pm.isInteractive) return
        pm.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP, "receptor:unlock").acquire(WAKE_LOCK_MS)
    }

    private suspend fun isPinConfigured(app: BrokerApp): Boolean {
        if (!Risks.isSwitchedOn(app, Risks.Switch.UNLOCK_PIN)) return false
        return when (val saved = app.savedPins.read()) {
            is SavedPinList.Listed -> saved.pins.any { it.target == PinTarget.LOCK_SCREEN }
            SavedPinList.NoProvider, SavedPinList.Failed -> throw PinRefusal.UNAVAILABLE.toFailure()
        }
    }

    suspend fun unlock(app: BrokerApp, call: Call): UnlockResult {
        return LockPinUse(
            app.screenPinEntry,
            { isPinConfigured(app) },
            { wake(app); delay(SETTLE_AFTER_WAKE_MS) },
            { Risks.isOnForCallingAgent(Risks.Switch.UNLOCK_PIN) },
            { isLocked(app) },
            { LockPinPad.reveal(app, it) },
            { AppGate.admitSavedUnlock(app, it) },
            { awaitUnlocked(app, TYPED_PIN_UNLOCK_WAIT_MS) },
            { wakeAndAsk(app, it) },
            { request, action, detail, outcome -> app.audit.record(request.caller.connectionId, action, detail, outcome) },
            { request, detail -> Risks.recordUse(app, request.caller.connectionId, Risks.Switch.UNLOCK_PIN, detail) },
        ).unlock(call)
    }

    private suspend fun wakeAndAsk(app: BrokerApp, call: Call): UnlockResult {
        if (shouldWakeAndAsk(app)) {
            BrokerNotifications.showUnlockRequest(app, call.caller.clientName)
            app.audit.record(call.caller.connectionId, AuditAction.UNLOCK_ASKED, "asked ${app.prefs.ownerName} to unlock the phone")
            val ok = try {
                awaitUnlocked(app, UnlockNotice.WAIT_MS)
            } finally {
                BrokerNotifications.clearUnlockRequest(app)
            }
            if (ok) return UnlockResult.OWNER_UNLOCKED
            throw Reasons.fail(Reason.NO_ANSWER, "${app.prefs.ownerName} didn't unlock the phone within 2 minutes.", "Tell them you need the phone unlocked, and try later.")
        }
        throw Reasons.fail(Reason.LOCKED, "The phone is locked, and ${app.prefs.ownerName} hasn't let Receptor wake it and ask.",
            "Ask ${app.prefs.ownerName} to unlock it.")
    }

    private suspend fun awaitUnlocked(app: BrokerApp, timeoutMs: Long): Boolean {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            if (!isLocked(app)) return true
            delay(LOCK_POLL_MS)
        }
        return !isLocked(app)
    }

}

class ScreenUnlock internal constructor(private val unlock: suspend (Call) -> UnlockResult) : Command() {
    constructor(app: BrokerApp) : this({ Unlock.unlock(app, it) })

    override val feature = Feature.PIN_UNLOCK
    override val name = "screen unlock"
    override val summary = "Unlock the phone, or ask the owner to. screen_unlock in receptor status says which, if either, you may do"
    override val tier = Tier.ACT
    override val details = """
        With "Unlock with your PIN" on and a saved PIN, only an agent with Full access, or
        Custom with that ability on, can unlock the phone. Other agents get a refusal straight away. Without PIN unlock, Receptor can
        wake the phone and ask the owner to unlock it, waiting up to 2 minutes. Prints {"result": "unlocked" | "already"}.
    """.trimIndent()

    override fun describe(call: Call) = Description(UnlockResult.TITLE, done = UnlockResult.find(call.extra[RESULT])?.done)

    override suspend fun run(call: Call): Int {
        val result = unlock(call)
        call.extra[RESULT] = result.name
        call.emit(buildJsonObject { put("result", result.key) })
        return Exit.OK
    }

    companion object {
        internal const val RESULT = "unlock"
    }
}
