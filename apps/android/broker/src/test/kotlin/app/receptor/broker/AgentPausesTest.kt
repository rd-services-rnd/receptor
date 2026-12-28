package app.receptor.broker

import app.receptor.broker.agents.AgentPauses
import app.receptor.broker.sandbox.SandboxAssignments
import receptor.core.auth.Connection
import receptor.core.policy.CodeAccess
import receptor.core.sandbox.SandboxAssignment
import receptor.core.sandbox.SandboxSlot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AgentPausesTest {
    private val connection = Connection("agent", "client", "Agent", "http://localhost", "grant", 0, 0)
    private val pausedConnections = mutableSetOf<String>()
    private val store = MemorySandboxStore()
    private val assignment = SandboxAssignment(SandboxSlot.OFFLINE1, 10001, "assignment")
    private val stops = mutableListOf<SandboxAssignment>()
    private val events = mutableListOf<String>()
    private var isStopAcknowledged = true
    private var isPhonePaused = false
    private var isHoldingAnswers = false
    private val heldAnswers = ArrayDeque<(Boolean) -> Unit>()
    private val sandboxes = SandboxAssignments(
        listCodeByConnection = { mapOf(connection.id to CodeAccess.OFFLINE) },
        store = store,
        listInstalled = { mapOf(assignment.slot to assignment.uid) },
        newId = { error("Pause must use the existing assignment") },
        requestStop = { sandbox, answer ->
            assertTrue(isPhonePaused || connection.id in pausedConnections)
            stops += sandbox
            if (isHoldingAnswers) heldAnswers.addLast(answer) else answer(isStopAcknowledged)
        },
        recordEvent = events::add,
    )
    private val pauses = AgentPauses(
        findConnection = { id -> connection.takeIf { it.id == id } },
        listConnectionIds = { listOf(connection.id) },
        isPauseSaved = pausedConnections::contains,
        writePauseIfConnected = { id, isPaused ->
            if (isPaused) pausedConnections.add(id) else pausedConnections.remove(id)
        },
        endCallsJobsAndApprovals = {},
        sandboxes = { sandboxes },
        recordAndPublishChange = { _, _ -> },
    )

    @Test fun pausingStopsTheAssignedSandboxAndKeepsItsAssignment() {
        store.save(connection.id, assignment)

        assertTrue(pauses.pause(connection.id))

        assertEquals(listOf(assignment), stops)
        assertEquals(assignment, store.find(connection.id))
    }

    @Test fun pausingWithoutAnAssignmentRequestsNoStop() {
        assertTrue(pauses.pause(connection.id))

        assertTrue(stops.isEmpty())
    }

    @Test fun pausingAnAlreadyPausedAgentRequestsNoStop() {
        store.save(connection.id, assignment)
        pausedConnections.add(connection.id)

        assertTrue(pauses.pause(connection.id))

        assertTrue(stops.isEmpty())
    }

    @Test fun anAcknowledgedPauseStopIsNotAskedAgain() {
        store.save(connection.id, assignment)
        pauses.pause(connection.id)

        sandboxes.requestPendingStops()

        assertEquals(listOf(assignment), stops)
        assertEquals(emptyList(), events)
    }

    @Test fun anUnacknowledgedPauseStopIsLoggedAndAskedAgainAtTheNextHeartbeatUntilAcknowledged() {
        store.save(connection.id, assignment)
        isStopAcknowledged = false
        pauses.pause(connection.id)

        sandboxes.requestPendingStops()
        isStopAcknowledged = true
        sandboxes.requestPendingStops()
        sandboxes.requestPendingStops()

        assertEquals(listOf(assignment, assignment, assignment), stops)
        assertEquals(List(2) { SandboxAssignments.PAUSE_STOP_RETRY_EVENT }, events)
        assertEquals(assignment, store.find(connection.id))
    }

    @Test fun aLateAnswerToAnEarlierPauseStopDoesNotEndTheStopOfANewerPause() {
        store.save(connection.id, assignment)
        isHoldingAnswers = true
        pauses.pause(connection.id)
        pauses.resumeFromOwner(connection.id)
        pauses.pause(connection.id)

        heldAnswers.removeFirst()(true)

        assertEquals(listOf(assignment, assignment), stops)
        heldAnswers.removeFirst()(true)
        sandboxes.requestPendingStops()
        assertEquals(listOf(assignment, assignment), stops)
    }

    @Test fun resumingEndsTheRetryOfAnUnacknowledgedPauseStop() {
        store.save(connection.id, assignment)
        isStopAcknowledged = false
        pauses.pause(connection.id)

        pauses.resumeFromOwner(connection.id)
        sandboxes.requestPendingStops()

        assertEquals(listOf(assignment), stops)
    }

    @Test fun anUnacknowledgedPauseStopIsNotAskedAgainOnceTheAssignmentIsGone() {
        store.save(connection.id, assignment)
        isStopAcknowledged = false
        pauses.pause(connection.id)

        store.delete(connection.id)
        sandboxes.requestPendingStops()

        assertEquals(listOf(assignment), stops)
    }

    @Test fun aSavedPauseStopsTheSandboxAgainAtStartAndRetriesUntilAcknowledged() {
        store.save(connection.id, assignment)
        pausedConnections.add(connection.id)
        isStopAcknowledged = false

        pauses.stopSandboxesOfPausedAgents()
        sandboxes.requestPendingStops()
        isStopAcknowledged = true
        sandboxes.requestPendingStops()
        sandboxes.requestPendingStops()

        assertEquals(listOf(assignment, assignment, assignment), stops)
        assertEquals(List(2) { SandboxAssignments.PAUSE_STOP_RETRY_EVENT }, events)
    }

    @Test fun anAgentWithoutASavedPauseIsNotStoppedAtStart() {
        store.save(connection.id, assignment)

        pauses.stopSandboxesOfPausedAgents()
        sandboxes.requestPendingStops()

        assertTrue(stops.isEmpty())
    }

    @Test fun pausingThePhoneStopsTheSandboxOfAnAgentThatIsNotPausedAndRetriesUntilAcknowledged() {
        store.save(connection.id, assignment)
        isPhonePaused = true
        isStopAcknowledged = false

        pauses.stopEverySandbox()
        isStopAcknowledged = true
        sandboxes.requestPendingStops()
        sandboxes.requestPendingStops()

        assertEquals(listOf(assignment, assignment), stops)
        assertEquals(assignment, store.find(connection.id))
    }

    @Test fun resumingThePhoneEndsTheRetryForAnAgentThatIsNotPaused() {
        store.save(connection.id, assignment)
        isPhonePaused = true
        isStopAcknowledged = false
        pauses.stopEverySandbox()

        isPhonePaused = false
        pauses.cancelStopsOfAgentsNotPaused()
        sandboxes.requestPendingStops()

        assertEquals(listOf(assignment), stops)
    }

    @Test fun resumingThePhoneKeepsTheRetryForAnAgentThatIsStillPaused() {
        store.save(connection.id, assignment)
        pausedConnections.add(connection.id)
        isPhonePaused = true
        isStopAcknowledged = false
        pauses.stopEverySandbox()

        isPhonePaused = false
        pauses.cancelStopsOfAgentsNotPaused()
        sandboxes.requestPendingStops()

        assertEquals(listOf(assignment, assignment), stops)
    }

    @Test fun resumingRequestsNoStop() {
        store.save(connection.id, assignment)
        pausedConnections.add(connection.id)

        pauses.resumeFromOwner(connection.id)

        assertFalse(pauses.isPaused(connection.id))
        assertTrue(stops.isEmpty())
    }
}
