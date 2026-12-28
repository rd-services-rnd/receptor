package receptor.core.audit

import receptor.core.ReceptorJson
import receptor.core.audit.AuditEntries.cmd
import receptor.core.audit.AuditEntries.riskOn
import receptor.core.policy.RiskyAbilityId
import receptor.core.prefs.StoredSwitch
import kotlin.test.Test
import kotlin.test.assertEquals

class ActivityPageTest {
    private fun page(
        log: List<AuditEntry>,
        limit: Int,
        cursor: ActivityCursor = ActivityCursor.Newest,
        current: Set<RiskyAbilityId> = emptySet(),
        risks: List<AuditEntry> = emptyList(),
    ) = pageWithStored(log, limit, cursor, current.associateWith { StoredSwitch.ON }, risks)

    private fun pageWithStored(
        log: List<AuditEntry>,
        limit: Int,
        cursor: ActivityCursor,
        stored: Map<RiskyAbilityId, StoredSwitch>,
        risks: List<AuditEntry> = emptyList(),
    ) = ActivityPage.build(ActivityPageRequest(cursor, limit), listNewestBefore(log), stored, risks, isLogFromGenesis = true) {}

    private fun listNewestBefore(log: List<AuditEntry>): (ActivityCursor, Int) -> List<AuditEntry> = { cursor, count ->
        log.filter { cursor !is ActivityCursor.Before || it.seq < cursor.seq }.sortedByDescending { it.seq }.take(count)
    }

    private fun system(seq: Long, action: AuditAction, outcome: String = "ok") =
        AuditEntries.build(seq, action.key, actor = AuditActor.SYSTEM, outcome = outcome)

    @Test fun `a page holds the newest entries first and says when older ones remain`() {
        val log = (1L..5L).map { cmd(it, "receptor status") }
        val first = page(log, limit = 2)
        assertEquals(listOf(5L, 4L), first.entries.map { it.seq })
        assertEquals(true, first.more)
        assertEquals(false, page(log.take(2), limit = 2).more)
        assertEquals(ActivityPage(emptyList(), more = false), page(emptyList(), limit = 2))
    }

    @Test fun `an older page starts before its cursor`() {
        val log = (1L..5L).map { cmd(it, "receptor status") }
        val older = page(log, limit = 2, cursor = ActivityCursor.Before(4))
        assertEquals(listOf(3L, 2L), older.entries.map { it.seq })
        assertEquals(true, older.more)
        assertEquals(false, page(log, limit = 2, cursor = ActivityCursor.Before(3)).more)
    }

    @Test fun `an older page judges each entry by the switches at its time, not today's`() {
        val log = listOf(cmd(1, "receptor sms send x hi"), riskOn(2, "Read one-time codes (kept on)"), cmd(3, "receptor sms send x hi"))
        val risks = log.filter(SyncedAbilities::isRiskEntry)
        val older = page(log, limit = 1, cursor = ActivityCursor.Before(2), current = setOf(RiskyAbilityId.READ_CODES), risks = risks)
        assertEquals(listOf("detail"), older.entries.map(::kindOf))
        val newer = page(log, limit = 2, current = setOf(RiskyAbilityId.READ_CODES), risks = risks)
        assertEquals(listOf("connection", "detail"), newer.entries.map(::kindOf))
    }

    @Test fun `with no risk entry to decide, a switch stored as on or unreadable counts as on`() {
        val log = listOf(cmd(1, "receptor sms send x hi"))
        val kinds = listOf(StoredSwitch.ON, StoredSwitch.OTHER, StoredSwitch.OFF, StoredSwitch.ABSENT).associateWith { stored ->
            pageWithStored(log, limit = 1, ActivityCursor.Newest, stored = mapOf(RiskyAbilityId.READ_CODES to stored)).entries.map(::kindOf)
        }
        assertEquals(listOf(listOf("connection"), listOf("connection"), listOf("detail"), listOf("detail")), kinds.values.toList())
    }

    @Test fun `a page leaves out what Receptor records for itself unless the phone's Activity shows it`() {
        val log = listOf(
            system(1, AuditAction.BROKER_START),
            system(2, AuditAction.SOCKET_REFUSED, "denied"),
            system(3, AuditAction.SIGNIN_TOKEN),
            system(4, AuditAction.SIGNIN_TOKEN, SignInRefusal.OUTCOME),
            system(5, AuditAction.UPDATE_DONE),
            AuditEntries.build(6, AuditAction.UPDATE_DONE.key, actor = "conn-1"),
        )
        val shown = page(log, limit = 10)
        assertEquals(listOf(6L, 5L, 4L), shown.entries.map { it.seq })
        assertEquals(listOf("update.done", "update.done", "signin.token"), shown.entries.map { it.action })
    }

    @Test fun `a page still fills to its limit past hidden entries, and more says whether an entry the owner sees remains`() {
        val hidden = (3L..8L).map { system(it, AuditAction.BROKER_START) }
        val log = listOf(cmd(1, "receptor status"), cmd(2, "receptor status")) + hidden + cmd(9, "receptor status")
        val first = page(log, limit = 2)
        assertEquals(listOf(9L, 2L), first.entries.map { it.seq })
        assertEquals(true, first.more)
        val last = page(log, limit = 2, cursor = ActivityCursor.Before(2))
        assertEquals(listOf(1L), last.entries.map { it.seq })
        assertEquals(false, last.more)
    }

    @Test fun `only hidden entries left before a page means no more`() {
        val log = (1L..4L).map { system(it, AuditAction.SOCKET_REFUSED, "denied") } + cmd(5, "receptor status")
        val newest = page(log, limit = 1)
        assertEquals(listOf(5L), newest.entries.map { it.seq })
        assertEquals(false, newest.more)
        assertEquals(ActivityPage(emptyList(), more = false), page(log, limit = 1, cursor = ActivityCursor.Before(5)))
    }

    @Test fun `the wire shape is the entries and whether more remain`() {
        val encoded = ReceptorJson.encodeToString(ActivityPage.serializer(), page(listOf(AuditEntries.build(1, "unlock.failed")), limit = 5))
        assertEquals("""{"entries":[{"type":"time","seq":1,"ts":1000,"action":"unlock.failed"}],"more":false}""", encoded)
    }

    private fun kindOf(entry: SyncedEntry) = ReceptorJson.encodeToJsonElement(SyncedEntry.serializer(), entry).let { (it as kotlinx.serialization.json.JsonObject)["type"].toString().trim('"') }
}
