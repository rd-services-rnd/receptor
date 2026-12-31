package app.receptor.broker.connection

import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import receptor.core.agents.AdditionProgress
import receptor.core.agents.AdditionProgress.Problem
import receptor.core.agents.AgentPhonesReply
import receptor.core.agents.ConnectedAgent
import receptor.core.agents.PhoneAddition
import receptor.core.agents.PhoneToAsk
import receptor.core.auth.Connection
import receptor.core.auth.hostedRef
import receptor.core.connect.ConnectClient
import receptor.core.connect.SetupEnding
import receptor.core.connect.SignInCollection
import receptor.core.remote.ConnectionRef
import receptor.server.hosted.PhoneAdding
import receptor.server.hosted.PhoneAdditions
import receptor.server.http.ClientMetadataFetch

private const val CLIENT_WAIT_MS = 10_000L
private const val CLIENT_RETRY_MS = 250L

class AgentPhones internal constructor(
    private val app: BrokerApp,
    private val fetchMetadata: suspend (url: String) -> JsonObject? = ClientMetadataFetch(BrokerLog::recordFailure)::fetch,
    private val findClient: () -> PhoneAdditions?,
) {
    private val isAdding = AtomicBoolean(false)

    @Volatile var listed: AgentPhonesReply<List<ConnectedAgent>>? = null
        private set

    @Volatile var progress: AdditionProgress = AdditionProgress.Idle
        private set

    suspend fun check() {
        listed = awaitClient()?.list() ?: AgentPhonesReply.Unclear
        app.changed()
    }

    private suspend fun awaitClient(): PhoneAdditions? = withTimeoutOrNull(CLIENT_WAIT_MS) {
        var client = findClient()
        while (client == null) {
            delay(CLIENT_RETRY_MS)
            client = findClient()
        }
        client
    }

    fun findPhoneToAsk(client: ConnectClient): PhoneToAsk = PhoneToAsk.find(listed, client.appHost)

    fun forgetResult() {
        if (progress is AdditionProgress.Failed || progress is AdditionProgress.Ended) show(AdditionProgress.Idle)
    }

    fun add(agent: ConnectedAgent, addition: PhoneAddition) {
        if (!isAdding.compareAndSet(false, true)) return
        show(AdditionProgress.Working)
        app.scope.launch {
            try {
                val result = BrokerLog.catchAndRecordFailureRethrowingCancellation("This phone could not be added") { run(agent, addition) }
                show(result.getOrDefault(AdditionProgress.Failed(Problem.NOT_REACHED)))
            } finally {
                isAdding.set(false)
            }
        }
    }

    private fun show(next: AdditionProgress) {
        progress = next
        app.changed()
    }

    private suspend fun run(agent: ConnectedAgent, addition: PhoneAddition): AdditionProgress {
        val client = findClient() ?: return AdditionProgress.Failed(Problem.NOT_REACHED)
        val outcome = PhoneAdding(client, app.auth, app.clock, fetchMetadata).add(agent, addition)
        when (outcome) {
            is PhoneAdding.Outcome.Added -> outcome.connection?.let(::markCollected)
            is PhoneAdding.Outcome.Failed -> outcome.unfinished?.takeUnless(SignInCollection::hasEverCollected)?.let { app.disconnect(it.id) }
            is PhoneAdding.Outcome.Unanswered -> return AdditionProgress.Ended(app.approvals.ended(outcome.pendingId)?.outcome?.toSetupEnding() ?: SetupEnding.RAN_OUT)
            PhoneAdding.Outcome.Unsupported -> {
                listed = AgentPhonesReply.Unsupported
                return AdditionProgress.Idle
            }
        }
        check()
        return if (outcome is PhoneAdding.Outcome.Failed) AdditionProgress.Failed(outcome.problem) else AdditionProgress.Idle
    }

    private fun markCollected(approved: Connection) {
        val ref = app.auth.connection(approved.id)?.let { ConnectionRef.find(it.hostedRef()) } ?: return
        app.auth.recordCollected(setOf(ref)).forEach(app.sharedFiles.owner::recordCollected)
    }
}
