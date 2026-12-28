package receptor.core.socket

import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.withTimeoutOrNull
import receptor.core.FailureRecorder
import receptor.core.files.PathKind
import receptor.core.files.PathKindResult
import receptor.core.wire.CommandInput

class SocketPathKinds(
    private val askForPathKind: suspend (String) -> Unit,
    private val inbox: ReceiveChannel<CommandInput>,
    private val recordFailure: FailureRecorder,
) {
    suspend fun read(path: String): PathKindResult {
        askForPathKind(path)
        return withTimeoutOrNull(ANSWER_TIMEOUT_MS) { findAnswer() } ?: run {
            recordFailure("Path kind answer timed out")
            PathKindResult.Unanswered
        }
    }

    private suspend fun findAnswer(): PathKindResult {
        for (input in inbox) {
            if (input is CommandInput.PathKindAnswer) return PathKindResult.Answered(input.kind.getOrDefault(PathKind.MISSING))
        }
        recordFailure("Command stream closed before a path kind answer")
        return PathKindResult.Unanswered
    }

    companion object {
        const val ANSWER_TIMEOUT_MS = 5_000L
    }
}
