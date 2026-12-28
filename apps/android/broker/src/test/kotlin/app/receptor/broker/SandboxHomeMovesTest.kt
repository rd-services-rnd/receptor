package app.receptor.broker

import app.receptor.broker.sandbox.SandboxHomeMoves
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import receptor.core.sandbox.SandboxAssignment
import receptor.core.sandbox.SandboxSlot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SandboxHomeMovesTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val from = SandboxAssignment(SandboxSlot.OFFLINE1, 10001, "source")
    private val to = SandboxAssignment(SandboxSlot.ONLINE1, 10002, "destination")

    private val failures = mutableListOf<String>()

    @Test fun aMoveCopiesBetweenTheTwoAssignmentsAndAnswersWithTheCopy() = runBlocking {
        val copies = mutableListOf<Pair<SandboxAssignment, SandboxAssignment>>()
        for (isCopied in listOf(true, false)) {
            val moves = SandboxHomeMoves(scope, { _, _ -> true }, { source, target -> copies += source to target; isCopied }, { failures += it })
            assertEquals(isCopied, moves.move(from, to))
        }
        assertEquals(listOf(from to to, from to to), copies)
    }

    @Test fun aMoveThatIsNotAllowedCopiesNothing() = runBlocking {
        val moves = SandboxHomeMoves(scope, { _, _ -> false }, { _, _ -> error("unexpected copy") }, { failures += it })

        assertFalse(moves.move(from, to))
    }

    @Test fun aCopyThatTakesTooLongIsNotTakenAsMoved() = runBlocking {
        val moves = SandboxHomeMoves(scope, { _, _ -> true }, { _, _ -> awaitCancellation() }, { failures += it }, timeoutMs = 10)

        assertFalse(moves.move(from, to))
        assertEquals(listOf("Sandbox home move did not report back"), failures)
    }

    @Test fun aCopyThatStartedFinishesWhenTheCallerStopsWaiting() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val proceed = CompletableDeferred<Unit>()
        val finished = CompletableDeferred<Boolean>()
        val moves = SandboxHomeMoves(scope, { _, _ -> true }, { _, _ -> started.complete(Unit); proceed.await(); finished.complete(true) }, { failures += it })
        val caller = launch(start = CoroutineStart.UNDISPATCHED) { moves.move(from, to) }

        started.await()
        caller.cancelAndJoin()
        proceed.complete(Unit)

        assertTrue(finished.await())
    }
}
