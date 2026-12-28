package app.receptor.broker

import app.receptor.broker.abilities.Abilities
import app.receptor.broker.phone.AndroidPlayback
import kotlinx.coroutines.runBlocking
import receptor.core.Clock
import receptor.core.Exit
import receptor.core.abilities.AbilityChoice
import receptor.core.abilities.AbilityId
import receptor.core.abilities.AbilityStatus
import receptor.core.abilities.GrantKind
import receptor.core.audit.AuditLog
import receptor.core.audit.MemoryAuditStore
import receptor.core.cli.Caller
import receptor.core.cli.CommandRegistry
import receptor.core.cli.Gate
import receptor.core.cli.MediaAction
import receptor.core.cli.MediaCommand
import receptor.core.features.Features
import kotlin.test.Test
import kotlin.test.assertEquals

class PlaybackAccessTest {
    @Test fun `playback and notifications have separate switches and one grant`() {
        val both = setOf(AbilityId.PLAYBACK, AbilityId.NOTIFICATIONS)
        val missing = GrantFactsFixtures.facts()
        assertEquals(listOf(GrantKind.NOTIFICATION_ACCESS), Abilities.planGrants(missing, both).map { it.kind })
        val allowed = GrantFactsFixtures.facts(specialAccessOn = setOf(Abilities.Special.NOTIFICATION_ACCESS))
        val playback = Abilities.get(AbilityId.PLAYBACK, Features.BASE)
        assertEquals(AbilityStatus.OFF, Abilities.toStatus(allowed, false, playback))
        assertEquals(listOf(playback), Abilities.listUsable(allowed, setOf(AbilityId.PLAYBACK)))
    }

    @Test fun `every media command checks both switches before reading the phone`() = runBlocking {
        val playback = AndroidPlayback(BrokerApp())
        val audit = AuditLog(MemoryAuditStore(), Clock { 0 })
        for (choice in listOf(AbilityChoice.PHONE_OFF, AbilityChoice.AGENT_OFF)) {
            val commands = CommandRegistry({}, Gate { call ->
                Abilities.check(call, Features.BASE, "Owner", {
                    assertEquals(AbilityId.PLAYBACK, it)
                    choice
                }) {}
            }).apply {
                MediaAction.entries.forEach { add(MediaCommand(it, playback) { audit }) }
            }
            for (action in MediaAction.entries) {
                val args = action.command.split(" ") + if (action == MediaAction.VOLUME) listOf("40") else emptyList()
                val exit = commands.dispatch(args, Caller("id", "Agent", ""), PathIo(emptyMap())) { _, _, failure ->
                    assertEquals(choice.blockingSwitch, failure?.blockingAbilitySwitch)
                }
                assertEquals(Exit.DENIED, exit, action.command)
            }
        }
    }
}
