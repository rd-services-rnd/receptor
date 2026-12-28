package receptor.core.changes

import receptor.core.Clock
import receptor.core.audit.AuditEntry
import receptor.core.audit.AuditLog
import receptor.core.audit.MemoryAuditStore
import receptor.core.cli.Call
import receptor.core.cli.Caller
import receptor.core.cli.Command
import receptor.core.cli.CommandRegistry
import receptor.core.cli.FakeIo
import receptor.core.cli.Outbound
import receptor.core.policy.AgentMode
import receptor.core.policy.Answer
import receptor.core.policy.ConfirmRequest
import receptor.core.policy.Policy
import receptor.core.policy.Sessions
import receptor.core.policy.Settings

class ChangeHarness(buildCommands: (() -> AuditLog) -> List<Command>) {
    private val clock = Clock { 0 }
    private val audit = AuditLog(MemoryAuditStore(), clock)
    val requests = mutableListOf<ConfirmRequest>()
    var mode = AgentMode.CAREFUL
    val unasked = mutableListOf<Outbound>()
    var onAsk: () -> Answer = { Answer.APPROVED }
    var io = FakeIo(clock)
        private set
    private val sessions = Sessions(clock)
    private val policy = Policy({ requests += it; onAsk() }, sessions, object : Settings {
        override fun findAgent(connectionId: String) = mode.settings
        override fun isAgentPaused(connectionId: String) = false
        override fun prepareUnaskedNotice(call: Call, kind: Outbound): () -> Unit = { unasked += kind }
    }, clock)
    private val registry = CommandRegistry({}, policy).apply { buildCommands { audit }.forEach(::add) }

    suspend fun run(vararg words: String): Int {
        io = FakeIo(clock)
        return registry.dispatch(words.toList() + "--json", Caller(CONNECTION, "Agent", ""), io)
    }

    fun markReadOtherPeoplesWords() = sessions.markUntrusted(CONNECTION, "a message")

    val output: String get() = io.out.toString().trim()
    val error: String get() = io.err.toString()
    val fields: Map<String, String> get() = checkNotNull(requests.last().description).fields.toMap()

    fun getLastAudit(): AuditEntry = audit.recent(1).single()

    private companion object {
        const val CONNECTION = "a"
    }
}
