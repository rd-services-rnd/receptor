package receptor.core.approval

import kotlinx.coroutines.CompletableDeferred
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ApprovalPoolTest {
    private data class Request(val id: String, val connectionId: String, val createdAt: Long)

    private fun newPool(maxEnded: Int = 50) = ApprovalPool<Request, String, String>(maxEnded)

    @Test fun `inline completion sees the owner for single and grouped answers`() {
        for (grouped in listOf(false, true)) {
            val pool = newPool()
            val deferred = CompletableDeferred<String>()
            val request = Request("r", "c", 1)
            pool.addOpen(request.id, request, request.createdAt, deferred)
            deferred.invokeOnCompletion {
                pool.finishAsk(request.id, request, deferred, null, "timeout") { if (it.isAnsweredByOwner) "owner" else "system" }
            }
            if (grouped) pool.endWhere({ true }, "ok", true) else assertTrue(pool.answer(request.id, "ok"))
            assertEquals("owner", pool.ended(request.id))
            assertEquals(0, pool.ownerAnsweredCount())
        }
    }

    @Test fun `closing an open request keeps it open and is forgotten when it ends`() {
        val pool = newPool()
        val deferred = CompletableDeferred<String>()
        val request = Request("r1", "c1", 10L)
        pool.closeUnanswered("r1")
        assertFalse(pool.isClosedByOwner("r1"))
        pool.addOpen(request.id, request, request.createdAt, deferred)
        assertFalse(pool.isClosedByOwner("r1"))
        pool.closeUnanswered("r1")
        assertTrue(pool.isClosedByOwner("r1"))
        assertEquals(listOf(request), pool.pending())
        pool.finishAsk("r1", request, deferred, timedReply = null, timeoutFallback = "timeout") { it.reply }
        assertFalse(pool.isClosedByOwner("r1"))
    }

    @Test fun `the last ending is found by what it was`() {
        val pool = newPool()
        listOf("a1", "b1", "a2", "b2").forEach { id ->
            pool.finishAsk(id, Request(id, "c1", 10L), CompletableDeferred(), timedReply = id, timeoutFallback = "timeout") { it.reply }
        }
        assertEquals("a2", pool.findLastEnded { it.startsWith("a") })
        assertNull(pool.findLastEnded { it.startsWith("c") })
    }

    @Test fun `answering an open request succeeds once, removes it immediately, and rejects a second answer`() {
        val pool = newPool()
        val deferred = CompletableDeferred<String>()
        val req = Request("r1", "c1", 10L)
        pool.addOpen(req.id, req, req.createdAt, deferred)

        assertTrue(pool.answer("r1", "ok"))
        assertFalse(pool.anyOpen())
        assertNull(pool.find("r1"))
        assertEquals(emptyList(), pool.pending())
        assertFalse(pool.answer("r1", "again"))
        assertTrue(deferred.isCompleted)
    }

    @Test fun `answering an already timed-out request returns false and finishAsk prunes ownerAnswered`() {
        val pool = newPool()
        val deferred = CompletableDeferred<String>()
        val req = Request("r1", "c1", 10L)
        pool.addOpen(req.id, req, req.createdAt, deferred)

        val result = pool.finishAsk("r1", req, deferred, timedReply = null, timeoutFallback = "timeout") {
            if (it.isTimedOut) "ran out" else it.reply
        }

        assertTrue(result.isTimedOut)
        assertFalse(result.isAnsweredByOwner)
        assertEquals("timeout", result.reply)
        assertEquals("ran out", pool.ended("r1"))
        assertFalse(pool.answer("r1", "late"))
        assertEquals(0, pool.ownerAnsweredCount())
    }

    @Test fun `finishAsk recovers a reply that won the lock right as timeout fired`() {
        val pool = newPool()
        val deferred = CompletableDeferred<String>()
        val req = Request("r1", "c1", 10L)
        pool.addOpen(req.id, req, req.createdAt, deferred)

        assertTrue(pool.answer("r1", "approved"))
        val result = pool.finishAsk("r1", req, deferred, timedReply = null, timeoutFallback = "timeout") {
            if (it.isTimedOut) "ran out" else it.reply
        }

        assertFalse(result.isTimedOut)
        assertTrue(result.isAnsweredByOwner)
        assertEquals("approved", result.reply)
        assertEquals("approved", pool.ended("r1"))
        assertEquals(0, pool.ownerAnsweredCount())
    }

    @Test fun `endWhere removes matching open requests and records owner flag only when asked`() {
        val pool = newPool()
        val d1 = CompletableDeferred<String>()
        val d2 = CompletableDeferred<String>()
        val r1 = Request("r1", "c1", 10L)
        val r2 = Request("r2", "c2", 20L)
        pool.addOpen(r1.id, r1, r1.createdAt, d1)
        pool.addOpen(r2.id, r2, r2.createdAt, d2)

        pool.endWhere({ it.connectionId == "c1" }, "agent-paused", isByOwner = false)

        assertNull(pool.find("r1"))
        assertEquals(listOf(r2), pool.pending())
        assertFalse(pool.answer("r1", "late"))
        val res1 = pool.finishAsk("r1", r1, d1, timedReply = "agent-paused", timeoutFallback = "timeout") { it.reply }
        assertFalse(res1.isAnsweredByOwner)
        assertFalse(res1.isTimedOut)

        pool.endWhere({ true }, "deny-all", isByOwner = true)
        assertFalse(pool.anyOpen())
        val res2 = pool.finishAsk("r2", r2, d2, timedReply = "deny-all", timeoutFallback = "timeout") { it.reply }
        assertTrue(res2.isAnsweredByOwner)
        assertEquals(0, pool.ownerAnsweredCount())
    }

    @Test fun `finishAsk prunes ownerAnswered even when the deferred was cancelled`() {
        val pool = newPool()
        val deferred = CompletableDeferred<String>()
        val req = Request("r1", "c1", 10L)
        pool.addOpen(req.id, req, req.createdAt, deferred)
        deferred.cancel()
        assertFalse(pool.answer(req.id, "late"))
        assertEquals(0, pool.ownerAnsweredCount())

        val result = pool.finishAsk("r1", req, deferred, timedReply = null, timeoutFallback = "timeout") {
            if (it.isTimedOut) "ran out" else it.reply
        }

        assertTrue(result.isTimedOut)
        assertFalse(result.isAnsweredByOwner)
        assertEquals("ran out", pool.ended("r1"))
        assertEquals(0, pool.ownerAnsweredCount())
    }

    @Test fun `ended evicts the oldest entries first and keeps the newest within limit`() {
        val pool = newPool(maxEnded = 50)
        for (i in 1..65) {
            val id = "r$i"
            val deferred = CompletableDeferred<String>()
            val req = Request(id, "c1", i.toLong())
            pool.addOpen(id, req, req.createdAt, deferred)
            pool.answer(id, "ok")
            pool.finishAsk(id, req, deferred, timedReply = "ok", timeoutFallback = "timeout") { "ended-$i" }
        }

        for (i in 1..15) {
            assertNull(pool.ended("r$i"), "r$i should have been evicted")
        }
        for (i in 16..65) {
            assertEquals("ended-$i", pool.ended("r$i"))
        }
    }
}
