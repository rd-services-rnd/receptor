package app.receptor.broker

import android.util.Log
import app.receptor.broker.abilities.Abilities
import app.receptor.broker.commands.Status
import app.receptor.broker.health.HealthRecordTypes
import receptor.core.features.Features
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import receptor.core.Exit
import receptor.core.ReceptorJson
import receptor.core.abilities.AbilityId
import receptor.core.cli.Caller
import receptor.core.cli.CommandRegistry

object StatusAbilitiesChecks {
    suspend fun verify(app: BrokerApp): Int {
        check(!app.screen.isEnabled()) { "Status ability checks need accessibility to be off" }
        val chosenBefore = Abilities.listChosen(app)
        try {
            AbilityId.entries.forEach { app.prefs.setAbility(it, false) }
            val allOff = Abilities.listFor(Features.BASE).joinToString(", ") { "${it.name.lowercase()} ${if (it.id == AbilityId.HEALTH && !HealthRecordTypes.isAvailable(app)) "not on this phone" else "off"}" }
            checkAbilitiesLine(app, allOff)
            app.prefs.setAbility(AbilityId.SCREEN, true)
            checkAbilitiesLine(app, allOff.replace("screen off", "screen needs access"))
        } finally {
            AbilityId.entries.forEach { app.prefs.setAbility(it, it in chosenBefore) }
        }
        return 2
    }

    private suspend fun checkAbilitiesLine(app: BrokerApp, expected: String) {
        val io = RecordingIo()
        val registry = CommandRegistry({ Log.w("ReceptorCommands", it) }) { null }.apply { add(Status(app)) }
        val code = registry.dispatch(listOf("status", "--json"), Caller("boundary-test", "Test", ""), io)
        check(code == Exit.OK) { "status: expected exit ${Exit.OK}, got $code" }
        val actual = ReceptorJson.parseToJsonElement(io.stdout.toString()).jsonObject.getValue("abilities").jsonPrimitive.content
        check(actual == expected) { "status: unexpected abilities line $actual" }
    }
}
