package app.receptor.broker.pin

import app.receptor.broker.BrokerApp
import app.receptor.broker.agents.OwnerPermissions
import app.receptor.broker.risk.Risks
import receptor.core.cli.Call
import receptor.core.cli.CommandFailure
import receptor.core.cli.Reason
import receptor.core.cli.Reasons
import receptor.core.features.Feature
import receptor.core.modules.pin.LockScreenPin

internal enum class UnlockWay(val runsCommand: Boolean) {
    WITHOUT_OWNER(runsCommand = true),
    ASKS_OWNER(runsCommand = true),
    NOT_IN_MODE(runsCommand = false),
    OWNER_ONLY(runsCommand = false),
    ;

    fun toStatusLine(owner: String): String = when (this) {
        WITHOUT_OWNER -> "`receptor screen unlock` unlocks the phone"
        ASKS_OWNER -> "`receptor screen unlock` asks $owner to unlock the phone"
        NOT_IN_MODE -> "not allowed in your mode. Ask $owner to unlock the phone"
        OWNER_ONLY -> "ask $owner to unlock the phone"
    }

    fun toLockedFailure(owner: String): CommandFailure = Reasons.fail(
        Reason.LOCKED, "The phone is locked.",
        if (runsCommand) "Run `receptor screen unlock` first." else "Ask $owner to unlock it.",
    )

    companion object {
        fun of(
            hasCommand: Boolean, canAct: Boolean, isPinUnlockOn: Boolean, canUsePinUnlock: Boolean, asksOwner: Boolean,
            pin: LockScreenPin? = null,
        ): UnlockWay = when {
            !hasCommand -> OWNER_ONLY
            !canAct -> NOT_IN_MODE
            isPinUnlockOn && (pin == LockScreenPin.UNKNOWN || pin == LockScreenPin.NO_PROVIDER) -> OWNER_ONLY
            isPinUnlockOn && pin != LockScreenPin.MISSING -> if (canUsePinUnlock) WITHOUT_OWNER else NOT_IN_MODE
            asksOwner -> ASKS_OWNER
            else -> OWNER_ONLY
        }

        fun ofCallingAgent(app: BrokerApp, connectionId: String, pin: LockScreenPin? = null): UnlockWay = of(
            hasCommand = app.features.has(Feature.PIN_UNLOCK),
            canAct = OwnerPermissions.findAgent(app, connectionId)?.settings?.canAct == true,
            isPinUnlockOn = Risks.isSwitchedOn(app, Risks.Switch.UNLOCK_PIN),
            canUsePinUnlock = Risks.isOnForCallingAgent(Risks.Switch.UNLOCK_PIN),
            asksOwner = Unlock.shouldWakeAndAsk(app),
            pin = pin,
        )
    }
}

internal fun buildLockedFailure(app: BrokerApp, call: Call): CommandFailure =
    UnlockWay.ofCallingAgent(app, call.caller.connectionId).toLockedFailure(app.prefs.ownerName)
