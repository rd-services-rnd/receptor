package receptor.server.http

import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

internal class ActiveCalls {
    private val jobs = ConcurrentHashMap.newKeySet<Job>()

    suspend fun <T> track(answer: suspend () -> T): T = coroutineScope {
        val job = coroutineContext.job
        jobs.add(job)
        try {
            answer()
        } finally {
            jobs.remove(job)
        }
    }

    suspend fun end(graceMs: Long) {
        val ending = jobs.toList()
        withTimeoutOrNull(graceMs) { ending.joinAll() }
        ending.forEach { it.cancel() }
    }
}
