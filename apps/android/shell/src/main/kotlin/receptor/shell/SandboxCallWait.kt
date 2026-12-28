package receptor.shell

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull

object SandboxCallWait {
    const val TIME_LIMIT_MS = 10_000L

    sealed interface Outcome<out T> {
        data class Answered<T>(val value: T) : Outcome<T>
        data object NoAnswer : Outcome<Nothing>
    }

    suspend fun <T> await(scope: CoroutineScope, timeLimitMs: Long = TIME_LIMIT_MS, call: suspend () -> T): Outcome<T> {
        val calling = scope.async { call() }
        return withTimeoutOrNull(timeLimitMs) { Outcome.Answered(calling.await()) } ?: Outcome.NoAnswer
    }
}
