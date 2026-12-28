package receptor.core.policy

import receptor.core.cli.Outbound
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AgentModeTest {
    private val every = Outbound.entries.toSet()

    @Test fun eachModeHasItsSettings() {
        assertEquals(
            listOf(
                AgentSettings(true, true, false, every, true, CodeAccess.NONE, InternetAccess.OFF, emptySet()),
                AgentSettings(false, false, false, every, true, CodeAccess.NONE, InternetAccess.OFF, emptySet()),
                AgentSettings(false, true, false, every, true, CodeAccess.NONE, InternetAccess.OFF, emptySet()),
                AgentSettings(false, true, true, emptySet(), true, CodeAccess.OFFLINE, InternetAccess.OFF, emptySet()),
                AgentSettings(false, true, true, emptySet(), false, CodeAccess.OFFLINE, InternetAccess.ALLOWED_SITES, emptySet()),
                AgentSettings(false, true, true, emptySet(), false, CodeAccess.ONLINE, InternetAccess.ANY_SITE, RiskyAbilityId.entries.toSet()),
            ),
            AgentMode.entries.map { it.settings },
        )
    }

    @Test fun eachModeHasItsStoredKeyInLadderOrder() {
        assertEquals(
            listOf("ask_me_first", "read_only", "careful", "trusted", "autopilot", "full_access"),
            AgentMode.entries.map { it.key },
        )
        AgentMode.entries.forEach { assertEquals(it, AgentMode.find(it.key)) }
        assertNull(AgentMode.find("custom"))
    }

    @Test fun signInStartsAtReadOnlyAndTheBrakeIsCareful() {
        assertEquals(AgentMode.READ_ONLY, AgentMode.AT_SIGN_IN)
        assertEquals(AgentMode.CAREFUL, AgentMode.BRAKE)
        assertEquals(AgentMode.entries.toSet(), (AgentMode.SHOWN_FIRST + AgentMode.MORE).toSet())
    }

    @Test fun onlyFullAccessComesWithRiskyAbilitiesAndItHasEveryOne() {
        assertEquals(mapOf(AgentMode.FULL_ACCESS to RiskyAbilityId.entries.toSet()), AgentMode.entries.associateWith { it.settings.riskyAbilities }.filterValues { it.isNotEmpty() })
    }

    @Test fun codeWidensFromNoneToOfflineToOnline() {
        assertTrue(CodeAccess.NONE.isNarrowerOrEqual(CodeAccess.OFFLINE))
        assertTrue(CodeAccess.OFFLINE.isNarrowerOrEqual(CodeAccess.ONLINE))
        assertFalse(CodeAccess.ONLINE.isNarrowerOrEqual(CodeAccess.OFFLINE))
        assertEquals(listOf("none", "offline", "online"), CodeAccess.entries.map { it.key })
    }

    @Test fun movingBetweenModesNeedsTheFingerprintExactlyWhenTheTargetIsWiderSomewhere() {
        val widening = AgentMode.entries.flatMap { from -> AgentMode.entries.map { to -> from to to } }
            .filter { (from, to) -> AgentChange.UseMode(to).plan(AgentRecord.build(from)).needsFingerprint }
            .map { (from, to) -> "${from.key}>${to.key}" }
        assertEquals(
            listOf(
                "ask_me_first>read_only", "ask_me_first>careful", "ask_me_first>trusted", "ask_me_first>autopilot", "ask_me_first>full_access",
                "read_only>ask_me_first", "read_only>careful", "read_only>trusted", "read_only>autopilot", "read_only>full_access",
                "careful>trusted", "careful>autopilot", "careful>full_access",
                "trusted>autopilot", "trusted>full_access",
                "autopilot>full_access",
            ),
            widening,
        )
    }

    @Test fun narrowingNeverNeedsTheFingerprint() {
        AgentMode.entries.forEach { from ->
            AgentMode.entries.forEach { to ->
                val narrowed = AgentChange.NarrowTo(to).plan(AgentRecord.build(from))
                assertFalse(narrowed.needsFingerprint, "${from.key} narrowed to ${to.key}")
                assertTrue(narrowed.after.settings.isNarrowerOrEqual(from.settings))
                assertTrue(narrowed.after.settings.isNarrowerOrEqual(to.settings))
            }
        }
        val singles = Outbound.entries.flatMap { listOf(AgentChange.SetAsking(it, true)) } + AgentChange.SetAsksAfterReading(true) + AgentChange.SetAnyApp(false)
        AgentMode.entries.forEach { from -> singles.forEach { assertFalse(it.plan(AgentRecord.build(from)).needsFingerprint, "$it from ${from.key}") } }
    }
}
