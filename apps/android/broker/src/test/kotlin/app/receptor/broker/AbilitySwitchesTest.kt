package app.receptor.broker

import app.receptor.broker.abilities.Abilities
import app.receptor.broker.abilities.AbilitySwitches
import receptor.core.abilities.AbilityId
import receptor.core.features.Features
import receptor.core.audit.AuditAction
import receptor.core.policy.PhoneSwitchChange
import kotlin.test.Test
import kotlin.test.assertEquals

class AbilitySwitchesTest {
    private val saved = mutableListOf<Pair<AbilityId, Boolean>>()
    private val recorded = mutableListOf<Pair<AuditAction, String>>()
    private val switches = AbilitySwitches({ id, isOn -> saved += id to isOn }, { Features.BASE }) { action, detail -> recorded += action to detail }

    @Test fun `turning an ability on saves it and records it by name`() {
        val ids = Abilities.listFor(Features.BASE).map { it.id }
        ids.forEach { switches.saveAndRecord(PhoneSwitchChange.SetAbility(it, true)) }
        assertEquals(ids.map { it to true }, saved)
        assertEquals(ids.map { AuditAction.ABILITY_ON to Abilities.get(it, Features.BASE).name }, recorded)
    }

    @Test fun `turning an ability off saves it and records it by name`() {
        val ids = Abilities.listFor(Features.BASE).map { it.id }
        ids.forEach { switches.saveAndRecord(PhoneSwitchChange.SetAbility(it, false)) }
        assertEquals(ids.map { it to false }, saved)
        assertEquals(ids.map { AuditAction.ABILITY_OFF to Abilities.get(it, Features.BASE).name }, recorded)
    }

    @Test fun `each write is one save and one entry`() {
        switches.saveAndRecord(PhoneSwitchChange.SetAbility(AbilityId.HEALTH, true))
        assertEquals(1, saved.size)
        assertEquals(1, recorded.size)
    }
}
