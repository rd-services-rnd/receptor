package app.receptor.broker.commands

import app.receptor.broker.BrokerApp
import app.receptor.broker.abilities.Abilities
import app.receptor.broker.abilities.GrantFacts
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.Exit
import receptor.core.abilities.AbilityId
import receptor.core.cli.Call
import receptor.core.cli.Command
import receptor.core.cli.Tier

class Perms internal constructor(
    private val readFacts: () -> GrantFacts,
    private val isOnForPhone: (AbilityId) -> Boolean,
    private val isOnForAgent: (String, AbilityId) -> Boolean,
) : Command() {
    constructor(app: BrokerApp) : this({ Abilities.getGrantFacts(app) }, { app.prefs.isAbilityOn(it) }, { connectionId, id -> app.prefs.isAgentAbilityOn(connectionId, id) })

    override val name = "perms"
    override val summary = "Android access Receptor holds for each ability, and what the owner has turned on"
    override val tier = Tier.METADATA

    override suspend fun run(call: Call): Int {
        val facts = readFacts()
        call.emitList(Abilities.listOnThisPhone(facts).map { toRow(it, facts, call.caller.connectionId) })
        return Exit.OK
    }

    private fun toRow(ability: Abilities.Ability, facts: GrantFacts, connectionId: String): JsonObject = buildJsonObject {
        put("ability", ability.id.key)
        put("name", ability.name)
        put("access", Abilities.toAccess(facts, ability).key)
        put("phone", toWord(isOnForPhone(ability.id)))
        put("agent", toWord(isOnForAgent(connectionId, ability.id)))
    }

    private fun toWord(isOn: Boolean) = if (isOn) "on" else "off"
}
