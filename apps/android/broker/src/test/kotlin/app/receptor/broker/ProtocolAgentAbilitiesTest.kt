package app.receptor.broker

import app.receptor.broker.abilities.AbilitySwitches
import app.receptor.broker.agents.OwnerConfirmation
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import receptor.core.abilities.AbilityId
import receptor.core.policy.AgentAbilityChange
import receptor.core.policy.AgentChange
import receptor.core.policy.ModeMoveUp
import receptor.core.prefs.StoredKey
import receptor.core.protocol.ProtocolFiles
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ProtocolAgentAbilitiesTest {
    private val pinned = ProtocolFiles.getObject("agent-abilities.json")
    private val audit = pinned.getValue("audit").jsonObject.mapValues { it.value.jsonPrimitive.content }

    @Test fun `each ability is stored separately for each connection`() {
        val template = pinned.getValue("storedKey").jsonPrimitive.content
        val actual = buildSet {
            for (connectionId in listOf("a", "b")) {
                for (ability in AbilityId.entries) {
                    val key = StoredKey.AgentAbility(connectionId, ability).value
                    assertEquals(template.replace("<connection id>", connectionId).replace("<ability key>", ability.key), key)
                    add(key)
                }
            }
        }
        assertEquals(2 * AbilityId.entries.size, actual.size)
    }

    @Test fun `turning off applies directly and turning on waits for a fingerprint`() {
        val agentName = "Agent B"
        val ability = AbilityId.LOCATION
        val pending = mutableListOf<() -> Unit>()
        val entries = mutableListOf<Triple<String, String, String>>()
        val owner = object : OwnerConfirmation {
            override fun askFingerprint(then: () -> Unit) { pending += then }
            override fun confirmProgramsStop(sandbox: receptor.core.sandbox.SandboxPlan, then: () -> Unit) = error("An ability change should never stop programs")
            override fun confirmInternet(then: () -> Unit) = error("An ability change should never change the sandbox")
            override fun confirmMoveUp(target: ModeMoveUp.Target, plan: receptor.core.policy.AgentPlan, sandbox: receptor.core.sandbox.SandboxPlan, then: (() -> Unit)?) =
                error("An ability change should never change the mode")
            override fun chooseSandboxFiles(change: AgentChange, then: (keepsFiles: Boolean) -> Unit) = error("An ability change should never change the sandbox")
            override fun showNoSandbox(code: receptor.core.policy.CodeAccess) = error("An ability change should never change the sandbox")
            override fun showSetupStillRunning() = error("An ability change should never start a sandbox setup")
        }
        var isOn = true
        fun ask(want: Boolean) {
            AbilitySwitches.askAgent(agentName, AgentAbilityChange(ability, want), owner, saveIfChanged = {
                val changed = isOn != want
                isOn = want
                changed
            }, getFeatures = { receptor.core.features.Features.BASE }) { actor, action, detail -> entries += Triple(actor, action.key, detail) }
        }

        val detail = audit.getValue("detail").replace("<agent>", agentName).replace("<ability name>", "Location")
        val off = Triple(audit.getValue("actor"), audit.getValue("off"), detail)
        val on = Triple(audit.getValue("actor"), audit.getValue("on"), detail)
        ask(false)
        assertFalse(isOn)
        assertTrue(pending.isEmpty())
        assertEquals(listOf(off), entries)

        ask(true)
        assertFalse(isOn)
        assertEquals(listOf(off), entries)
        pending.single().invoke()
        assertTrue(isOn)
        assertEquals(listOf(off, on), entries)
    }
}
