package receptor.core.cli

import kotlinx.coroutines.test.runTest
import receptor.core.Clock
import receptor.core.Exit
import receptor.core.policy.AgentMode
import receptor.core.policy.Answer
import receptor.core.policy.Policy
import receptor.core.policy.Sessions
import receptor.core.policy.Settings
import receptor.core.audit.AuditLog
import receptor.core.audit.MemoryAuditStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NotifPostTest {
    private var now = 0L
    private val clock = Clock { now }
    private val audit = AuditLog(MemoryAuditStore(), clock)
    private val sent = mutableListOf<Pair<String, String>>()
    private val io = FakeIo(clock)
    private val commands = CommandRegistry({}, Gate { null }).apply {
        add(NotifPost({ audit }) { sender, text -> sent += sender to text })
    }

    private suspend fun post(actor: String, vararg flags: String) =
        commands.dispatch(listOf("notif", "post") + flags, Caller(actor, "Test\u202e agent", ""), io)

    @Test fun postsOnlyTheMessageAndUsesTheAuthenticatedName() = runTest {
        assertEquals(Exit.OK, post("a", "--text", "Locker 14", "--json"))
        assertEquals(listOf("Test agent" to "Locker 14"), sent)
        assertEquals("{\"posted\":true}\n", io.out.toString())
        val entry = audit.recent(1).single()
        assertEquals("a", entry.actor)
        assertEquals("notif.post", entry.action)
        assertEquals("", entry.detail)
    }

    @Test fun rejectsMissingRepeatedMultilineAndSpoofedText() = runTest {
        assertEquals(Exit.USAGE, post("a"))
        assertEquals(Exit.USAGE, post("a", "--text", "one", "--text", "two"))
        for (bad in listOf(" ", "a\nb", "a\u202eb", "a\u2028b", "x".repeat(241))) {
            assertEquals(Exit.USAGE, post("a", "--text", bad))
        }
        assertTrue(sent.isEmpty())
        assertEquals(Exit.OK, post("a", "--text", "🔔".repeat(240)))
        assertEquals("posted\n", io.out.toString())
    }

    @Test fun commandAuditKeepsTheCallIdWithoutMessageText() {
        val detail = """{"call":"test","cmd":"receptor notif post --text private"}"""
        val recorded = audit.recordFromRuntime("agent", "exec", detail, "started")
        assertEquals("""{"call":"test","cmd":"receptor notif post"}""", recorded.detail)
        val unrelated = """{"call":"test","cmd":"receptor notif list --app post"}"""
        assertEquals(unrelated, audit.recordFromRuntime("agent", "exec", unrelated, "started").detail)
        assertTrue(audit.verify().ok)
    }

    @Test fun postingNeedsAnActingAgentAndHonoursStepApproval() = runTest {
        var mode = AgentMode.READ_ONLY
        var prompts = 0
        val policy = Policy({ prompts++; Answer.DECLINED }, Sessions(clock), object : Settings {
            override fun findAgent(connectionId: String) = mode.settings
            override fun isAgentPaused(connectionId: String) = false
        }, clock)
        val registry = CommandRegistry({}, policy).apply { add(commands.commands().single()) }
        suspend fun attempt() = registry.dispatch(listOf("notif", "post", "--text", "hello"), Caller("a", "Agent", ""), io)
        assertEquals(Exit.DENIED, attempt())
        assertEquals(0, prompts)
        mode = AgentMode.ASK_ME_FIRST
        assertEquals(Exit.DENIED, attempt())
        assertEquals(1, prompts)
        assertTrue(sent.isEmpty())
        mode = AgentMode.CAREFUL
        assertEquals(Exit.OK, attempt())
        assertEquals(1, sent.size)
    }

    @Test fun quotasCountSuccessfulCallsAcrossJobsAndAgents() = runTest {
        repeat(3) { assertEquals(Exit.OK, post("a", "--text", "hello")) }
        assertEquals(Exit.RETRY_LATER, post("a", "--text", "hello"))
        repeat(7) { assertEquals(Exit.OK, post("other$it", "--text", "hello")) }
        now = 59_999
        assertEquals(Exit.RETRY_LATER, post("b", "--text", "hello"))
        assertEquals(10, sent.size)
        now++
        assertEquals(Exit.OK, post("a", "--text", "hello"))
    }
}
