package app.receptor.broker.pin

import app.receptor.broker.apps.AppGate
import app.receptor.broker.BrokerApp
import app.receptor.broker.risk.OwnScreenGuard
import app.receptor.broker.R
import app.receptor.broker.screen.checkScreenAllowed
import app.receptor.broker.apps.requireScreenAccess
import receptor.core.apps.AppLabels.Fallback
import receptor.core.cli.Call
import receptor.core.cli.Command
import receptor.core.cli.Tier
import receptor.core.features.Feature
import receptor.core.Exit
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class ScreenPin internal constructor(private val typePin: suspend (Call) -> String) : Command() {
    constructor(app: BrokerApp) : this({ call -> buildAppPinUse(app).type(call) })

    override val feature = Feature.PIN_UNLOCK
    override val name = "screen pin"
    override val summary = "Type the owner's saved PIN into the app in front (only apps they saved one for)"
    override val tier = Tier.ACT
    override val details = """
        When an app on screen asks for its PIN (a banking app, say), Receptor types the PIN the
        owner saved for that app in PIN Unlock. You never see the PIN.
        Get to the app's PIN screen first: Receptor types the PIN only into a password field, and
        refuses with reason not-password-field otherwise. Prints {"result": "typed", "app": <package>}; check the
        screen afterwards, as some apps want a button pressed too.
    """.trimIndent()

    override suspend fun run(call: Call): Int {
        val pkg = typePin(call)
        call.emit(buildJsonObject { put("result", "typed"); put("app", pkg) })
        return Exit.OK
    }

    companion object {
        private fun buildAppPinUse(app: BrokerApp) = AppPinUse(
            app.screenPinEntry,
            { app.screen.snapshot(it, keyboard = true) },
            { app.labels.readOrUsePackageName(it, Fallback.ANY_FAILURE) },
            { call, frame -> AppGate.admit(app, call, frame.packageName, frame = frame) },
            { call, label, appName ->
                app.policy.admitPinUse(call) { request ->
                    app.approvals.askToTypePin(request, app.getString(R.string.approval_pin_use, label, appName))
                }
            },
            { AppGate.awaitNoRequests(app, it.caller.connectionId) },
            { call, pkg ->
                app.screen.requireActAllowed(call)
                app.prefs.apps()[pkg].requireScreenAccess(read = false)
                checkScreenAllowed(app, call, pkg, OwnScreenGuard.Use.ACT)
            },
            { call, action, detail, outcome -> app.audit.record(call.caller.connectionId, action, detail, outcome) },
        )
    }
}
