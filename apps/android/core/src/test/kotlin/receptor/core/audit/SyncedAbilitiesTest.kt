package receptor.core.audit

import receptor.core.audit.AuditEntries.build
import receptor.core.audit.AuditEntries.cmd
import receptor.core.audit.AuditEntries.riskOff
import receptor.core.audit.AuditEntries.riskOn
import receptor.core.policy.RiskyAbilityId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SyncedAbilitiesTest {
    private fun before(seq: Long, current: Set<RiskyAbilityId>, risks: List<AuditEntry>, isLogFromGenesis: Boolean = true) =
        SyncedAbilities.buildBefore(seq, current, risks, isLogFromGenesis)

    private fun convertFrom(start: SyncedAbilities, entries: List<AuditEntry>) = SyncedEntry.toSyncedEntries(entries, start) {}

    private fun hiddenSeqs(synced: List<SyncedEntry>) = synced.filterIsInstance<SyncedEntry.WithConnection>().map { it.seq }

    @Test fun `a read that starts mid-log with an ability already on hides commands from its first entry`() {
        val log = listOf(riskOn(1, "Fill password fields (kept on)"), cmd(2, "receptor status"), cmd(3, "receptor sms send x hi"))
        val start = before(2, setOf(RiskyAbilityId.PASSWORDS), log)
        assertEquals(setOf(RiskyAbilityId.PASSWORDS), start.on)
        assertEquals(listOf(2L, 3L), hiddenSeqs(convertFrom(start, log.drop(1))))
    }

    @Test fun `with no history before the cursor, the broker's current state decides`() {
        val start = before(10, setOf(RiskyAbilityId.READ_CODES), emptyList(), isLogFromGenesis = false)
        assertTrue(start.hidesCommandDetail)
        assertFalse(before(10, emptySet(), emptyList(), isLogFromGenesis = false).hidesCommandDetail)
    }

    @Test fun `an ability switched off after the cursor was on before it`() {
        assertEquals(setOf(RiskyAbilityId.PASS_CODES), before(5, emptySet(), listOf(riskOff(7, "Pass codes on"))).on)
    }

    @Test fun `an ability first switched on after the cursor was off before it only when the log reaches back to its start`() {
        val risks = listOf(riskOn(7, "Pass codes on (kept on)"))
        assertEquals(emptySet(), before(5, setOf(RiskyAbilityId.PASS_CODES), risks).on)
        assertEquals(setOf(RiskyAbilityId.PASS_CODES), before(5, setOf(RiskyAbilityId.PASS_CODES), risks, isLogFromGenesis = false).on)
    }

    @Test fun `the latest entry before the cursor wins over the current state`() {
        val risks = listOf(riskOn(1, "Fill password fields (kept on)"), riskOff(2, "Fill password fields"), riskOn(9, "Fill password fields (kept on)"))
        assertEquals(emptySet(), before(5, setOf(RiskyAbilityId.PASSWORDS), risks).on)
    }

    @Test fun `across a mode change the risk entries decide and the mode entry is ignored`() {
        val log = listOf(
            cmd(1, "receptor sms send x one"),
            build(2, AuditAction.MODE_SET.key, "Claude: Careful to Full access", actor = "owner"),
            riskOn(3, "Fill password fields (kept on)"),
            cmd(4, "receptor sms send x two"),
            build(5, AuditAction.MODE_SET.key, "Claude: Full access to Careful", actor = "owner"),
            riskOff(6, "Fill password fields"),
            cmd(7, "receptor sms send x three"),
        )
        val synced = convertFrom(before(1, emptySet(), log), log)
        assertEquals(listOf(4L), hiddenSeqs(synced))
    }

    @Test fun `a switch turned off hides commands only until then, and another switch turned on does not extend it`() {
        val log = listOf(
            riskOn(1, "Read one-time codes (kept on)"),
            cmd(2, "receptor sms send x one"),
            build(3, AuditAction.BROKER_START.key, "", actor = "system"),
            riskOff(4, "Read one-time codes"),
            riskOn(5, "Tap in Settings, installers and the Play Store (kept on)"),
            cmd(6, "receptor sms send x two"),
        )
        val synced = convertFrom(before(1, emptySet(), log), log)
        assertEquals(listOf(2L), hiddenSeqs(synced))
    }

    @Test fun `a risk entry nobody can read keeps commands hidden from then on`() {
        val log = listOf(cmd(1, "receptor status"), riskOn(2, "A title from a later build"), cmd(3, "receptor status"), riskOff(4, "A title from a later build"), cmd(5, "receptor status"))
        assertEquals(listOf(1L, 3L, 5L), hiddenSeqs(convertFrom(before(1, emptySet(), log), log)))
        assertTrue(before(3, emptySet(), log).hidesCommandDetail)
    }

    @Test fun `a switch-off nobody can read after the cursor hides commands before it`() {
        val log = listOf(cmd(1, "receptor status"), riskOff(2, "A title from a later build"), cmd(3, "receptor status"))
        assertTrue(before(1, emptySet(), log).hidesCommandDetail)
        assertTrue(before(1, emptySet(), log, isLogFromGenesis = false).hidesCommandDetail)
        assertEquals(listOf(1L, 3L), hiddenSeqs(convertFrom(before(1, emptySet(), log), log)))
    }

    @Test fun `a switch-off nobody can read before the cursor hides the commands after it`() {
        val log = listOf(riskOff(1, "A title from a later build"), cmd(2, "receptor status"))
        assertTrue(before(2, emptySet(), log).hidesCommandDetail)
        assertEquals(listOf(2L), hiddenSeqs(convertFrom(before(1, emptySet(), log), log)))
    }

    @Test fun `a switch-on nobody can read after the cursor hides commands before it when the log does not reach its start`() {
        val log = listOf(cmd(1, "receptor status"), riskOn(2, "A title from a later build"))
        assertTrue(before(1, emptySet(), log, isLogFromGenesis = false).hidesCommandDetail)
        assertFalse(before(1, emptySet(), log, isLogFromGenesis = true).hidesCommandDetail)
    }

    @Test fun `entries are converted in log order whatever order they arrive in`() {
        val log = listOf(cmd(3, "receptor status"), riskOn(2, "Fill password fields (kept on)"), cmd(1, "receptor status"))
        assertEquals(listOf(1L, 2L, 3L), convertFrom(before(1, emptySet(), log), log).map { it.seq })
        assertEquals(listOf(3L), hiddenSeqs(convertFrom(before(1, emptySet(), log), log)))
    }
}
