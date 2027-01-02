package receptor.core.cli

import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.async
import kotlinx.coroutines.CompletableDeferred
import receptor.core.policy.CameraSessions
import kotlin.test.assertNull
import kotlin.test.assertFalse
import receptor.core.Clock
import receptor.core.Exit
import receptor.core.audit.AuditLog
import receptor.core.audit.MemoryAuditStore
import receptor.core.policy.AgentMode
import receptor.core.policy.AgentRecord
import receptor.core.policy.Answer
import receptor.core.policy.Policy
import receptor.core.policy.Sessions
import receptor.core.policy.Settings
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CamPhotoTest {
    private val clock = Clock { 1 }
    private val audit = AuditLog(MemoryAuditStore(), clock)
    private val io = FakeIo(clock)
    private var mode = AgentMode.FULL_ACCESS
    private var paused = false
    private var denyOnApproval = false
    private var denied = false
    private var revoked = false
    private val captures = mutableListOf<CamPhoto.Lens>()
    private var prompts = 0
    private var interruption: Reason? = null
    private var elapsedMs = 0L
    private val sessions = CameraSessions { elapsedMs }
    private var waiting: CompletableDeferred<Unit>? = null
    private val asked = CompletableDeferred<Unit>()
    private var answer = Answer.APPROVED
    private val policy = Policy({ request ->
        assertTrue(request.startsCamera)
        assertEquals("Use your camera", request.description?.title)
        asked.complete(Unit)
        waiting?.await()
        if (denyOnApproval) denied = true
        prompts++
        answer
    }, Sessions(clock), object : Settings {
        override fun findAgentRecord(connectionId: String) = AgentRecord.build(mode)
        override fun isAgentPaused(connectionId: String) = paused
    }, clock)
    private val camera = CamPhoto({ audit }, { "id" }, { call, lens ->
        assertEquals("agent", call.caller.connectionId)
        assertEquals(receptor.core.policy.CameraAccess.forAgent(AgentRecord.build(mode)), call.cameraAccess)
        val shot = sessions.submit(call, lens)
        assertTrue(sessions.requireSession(call).shots.receive() === shot)
        interruption?.let { reason ->
            val session = sessions.requireSession(call)
            assertTrue(sessions.claim(session.id) === session)
            assertNull(sessions.claim(session.id))
            sessions.end(session, Reasons.fail(reason, "Camera stopped."))
            assertTrue(session.ended.isCompleted)
            assertFalse(shot.result.complete(CamPhoto.Photo(byteArrayOf(1), 1, 1)))
            shot.result.await()
        }
        captures += lens
        CamPhoto.Photo(byteArrayOf(1, 2), 640, 480)
    }, { if (denied || revoked && captures.isNotEmpty()) throw Reasons.fail(Reason.ABILITY_OFF, "Camera is off.") }, sessions)
    private val commands = CommandRegistry({}, policy).apply { add(camera) }

    private suspend fun photo(vararg args: String) =
        commands.dispatch(listOf("cam", "photo") + args, Caller("agent", "Agent", ""), io)

    @Test fun savesOneJpegAndPrintsTheDefaultPath() = runTest {
        assertEquals(Exit.OK, photo())
        assertEquals(listOf(CamPhoto.Lens.BACK), captures)
        assertEquals("~/.receptor/out/cam-id.jpg\n", io.out.toString())
        assertContentEquals(byteArrayOf(1, 2), io.files[io.out.toString().trim()])
    }

    @Test fun returnsDimensionsAndRecordsOnlyTheLens() = runTest {
        assertEquals(Exit.OK, photo("--lens", "front", "--out", "private.jpg", "--json"))
        assertEquals("""{"path":"private.jpg","lens":"front","width":640,"height":480}""", io.out.toString().trim())
        val entry = audit.recent(1).single()
        assertEquals("cam.photo", entry.action)
        assertEquals("front", entry.detail)
        assertEquals("agent", entry.actor)
        val detail = """{"call":"test","cmd":"receptor cam photo --out private.jpg"}"""
        assertEquals("""{"call":"test","cmd":"receptor cam photo"}""", audit.recordFromRuntime("agent", "exec", detail, "started").detail)
        assertTrue(audit.verify().ok)
    }

    @Test fun rejectsReadOnlyPausesAndMalformedRequestsBeforeOpeningTheCamera() = runTest {
        mode = AgentMode.READ_ONLY
        assertEquals(Exit.DENIED, photo())
        mode = AgentMode.FULL_ACCESS
        paused = true
        assertEquals(Exit.UNAVAILABLE, photo())
        paused = false
        assertEquals(Exit.USAGE, photo("--lens", "wide"))
        assertEquals(Exit.USAGE, photo("--lens", "front", "--lens", "back"))
        assertEquals(Exit.USAGE, photo("argument"))
        assertTrue(captures.isEmpty())
    }

    @Test fun cameraRevokedWhileAnsweringStopsBeforeCapture() = runTest {
        mode = AgentMode.TRUSTED
        val blocked = CompletableDeferred<Unit>()
        waiting = blocked
        val result = async { photo() }
        asked.await()
        denied = true
        blocked.complete(Unit)
        assertEquals(Exit.DENIED, result.await())
        assertEquals(1, prompts)
        assertTrue(captures.isEmpty())
        assertNull(sessions.active())
    }

    @Test fun missingAccessRefusesBeforeAsking() = runTest {
        mode = AgentMode.CAREFUL
        denied = true
        assertEquals(Exit.DENIED, photo())
        assertEquals(0, prompts)
        assertNull(sessions.active())
        assertTrue(captures.isEmpty())
    }

    @Test fun onlyAutopilotAndFullAccessSkipTheQuestion() = runTest {
        for (candidate in AgentMode.entries - AgentMode.READ_ONLY) {
            sessions.active()?.let { sessions.end(it) }
            mode = candidate
            prompts = 0
            assertEquals(Exit.OK, photo(), mode.label)
            assertEquals(if (mode == AgentMode.FULL_ACCESS || mode == AgentMode.AUTOPILOT) 0 else 1, prompts, mode.label)
        }
    }

    @Test fun aBatchChecksReadOnlyAndAllowsCareful() = runTest {
        val step = Call(camera, Args.parse(emptyList(), camera.allOptions()), Caller("agent", "Agent", ""), io, emptyList(), {})
        mode = AgentMode.READ_ONLY
        assertEquals("read-only", policy.askBatch(step, listOf(step))?.reason)
        mode = AgentMode.CAREFUL
        assertEquals(null, policy.askBatch(step, listOf(step)))
        assertEquals(0, prompts)
    }

    @Test fun aBatchCannotStartTheSessionButTheSecondLensSharesTheAnswer() = runTest {
        mode = AgentMode.ASK_ME_FIRST
        val caller = Caller("agent", "Agent", "gateway", preApproved = mutableSetOf())
        val step = Call(camera, Args.parse(emptyList(), camera.allOptions()), caller, io, emptyList(), {})
        assertEquals(null, policy.askBatch(step, listOf(step, step)))
        assertEquals(0, prompts)
        caller.preApproved?.add(Policy.commandLine(step))
        assertEquals(Exit.OK, commands.dispatch(listOf("cam", "photo"), caller, io))
        answer = Answer.DECLINED
        assertEquals(Exit.OK, commands.dispatch(listOf("cam", "photo", "--lens", "front"), caller, io))
        assertEquals(1, prompts)
        val session = requireNotNull(sessions.active())
        assertEquals(2, session.count)
        sessions.end(session)
        assertEquals(Exit.DENIED, commands.dispatch(listOf("cam", "photo"), caller, io))
        assertEquals(2, prompts)
        assertEquals(2, captures.size)
        assertNull(sessions.active())
    }

    @Test fun accessDeniedBeforeAskingRecordsOneRefusal() = runTest {
        denied = true
        mode = AgentMode.CAREFUL
        assertEquals(Exit.DENIED, photo())
        assertEquals(0, prompts)
        assertEquals("refused", audit.recent(2).single().outcome)
    }

    @Test fun accessLostDuringApprovalRecordsOneRefusal() = runTest {
        denyOnApproval = true
        mode = AgentMode.CAREFUL
        assertEquals(Exit.DENIED, photo())
        assertEquals(1, prompts)
        assertEquals("refused", audit.recent(2).single().outcome)
    }

    @Test fun refusalsRecordOnePhotoAttemptWithoutThePath() = runTest {
        mode = AgentMode.READ_ONLY
        assertEquals(Exit.DENIED, photo("--lens", "front", "--out", "private.jpg"))
        val entry = audit.recent(2).single()
        assertEquals("cam.photo", entry.action)
        assertEquals("front", entry.detail)
        assertEquals("refused", entry.outcome)
        assertTrue(captures.isEmpty())
    }

    @Test fun revocationAfterTheShutterStopsDeliveryAndRecordsFailure() = runTest {
        revoked = true
        assertEquals(Exit.DENIED, photo())
        assertTrue(io.files.isEmpty())
        assertEquals("failed", audit.recent(2).single().outcome)
    }

    @Test fun anotherCallerOrSignInCannotUseTheCameraOrResetItsTimer() = runTest {
        mode = AgentMode.ASK_ME_FIRST
        assertEquals(Exit.OK, photo())
        val session = requireNotNull(sessions.active())
        elapsedMs = CameraSessions.IDLE_MS - 1
        for (actor in listOf("agent", "other")) {
            assertEquals(Exit.RETRY_LATER, commands.dispatch(listOf("cam", "photo"), Caller(actor, "Agent", "different"), io))
        }
        assertEquals(1, prompts)
        assertTrue(session === sessions.active())
        elapsedMs++
        assertNull(sessions.active())
        assertTrue(session.ended.isCompleted)
        assertEquals(Exit.OK, photo())
        assertEquals(2, prompts)
    }

    @Test fun anOldAnswerCannotTakeTheNextSessionsPhoto() = runTest {
        mode = AgentMode.ASK_ME_FIRST
        val blocked = CompletableDeferred<Unit>()
        waiting = blocked
        val first = async { photo() }
        asked.await()
        assertEquals(Exit.RETRY_LATER, photo())
        val old = requireNotNull(sessions.active())
        assertFalse(old.launchFinished.isCompleted)
        sessions.end(old)
        assertTrue(old.launchFinished.isCompleted)
        waiting = null
        assertEquals(Exit.OK, photo())
        blocked.complete(Unit)
        assertEquals(Exit.DENIED, first.await())
        assertEquals(1, captures.size)
        assertEquals(2, prompts)
        assertNull(sessions.claim(old.id))
        assertEquals(1, sessions.active()?.count)
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test fun anUnansweredQuestionReleasesTheCameraAtTheCallDeadline() = runTest {
        mode = AgentMode.ASK_ME_FIRST
        waiting = CompletableDeferred()
        assertEquals(Exit.UNAVAILABLE, photo())
        assertEquals(55_000L, testScheduler.currentTime)
        assertNull(sessions.active())
        assertTrue(captures.isEmpty())
    }

    @Test fun viewingNeedsTheSameFileBytesAndSessionAndDoesNotExtendIt() = runTest {
        mode = AgentMode.ASK_ME_FIRST
        assertEquals(Exit.OK, photo())
        val session = requireNotNull(sessions.active())
        val path = io.out.toString().trim()
        elapsedMs = CameraSessions.IDLE_MS - 1
        assertTrue(sessions.matches(session, path, byteArrayOf(1, 2)))
        assertFalse(sessions.matches(session, path, byteArrayOf(2, 1)))
        assertFalse(sessions.matches(session, "other", byteArrayOf(1, 2)))
        elapsedMs++
        assertFalse(sessions.matches(session, path, byteArrayOf(1, 2)))
    }

    @Test fun aPhotoRestartsTheIdleClockAndAnOldCloseCannotEndANewSession() = runTest {
        assertEquals(Exit.OK, photo())
        val first = requireNotNull(sessions.active())
        elapsedMs = CameraSessions.IDLE_MS - 1
        assertEquals(Exit.OK, photo())
        elapsedMs++
        assertEquals(2, sessions.active()?.count)
        sessions.end(first)
        assertEquals(Exit.OK, photo())
        sessions.end(first)
        assertEquals(1, sessions.active()?.count)
    }

    @Test fun everyInterruptionFailsTheWaitingShotAndDiscardsItsApproval() = runTest {
        mode = AgentMode.ASK_ME_FIRST
        val interruptions = listOf(
            Reason.DECLINED, Reason.UNAVAILABLE, Reason.BUSY, Reason.PAUSED, Reason.READ_ONLY,
            Reason.NEVER, Reason.ABILITY_OFF, Reason.LOCKED,
        )
        for ((index, reason) in interruptions.withIndex()) {
            interruption = reason
            assertEquals(reason.exit, photo(), reason.key)
            assertEquals(index + 1, prompts)
            assertNull(sessions.active())
            assertTrue(io.files.isEmpty())
        }
        interruption = null
        assertEquals(Exit.OK, photo())
        assertEquals(interruptions.size + 1, prompts)
        assertEquals(1, captures.size)
    }

    @Test fun endingDuringTheWriteLeavesTheDestinationUntouched() = runTest {
        io.beforeReplace = { sessions.end(requireNotNull(sessions.active())) }
        assertEquals(Exit.DENIED, photo("--out", "new.jpg"))
        assertTrue(io.files.isEmpty())
        val original = byteArrayOf(9)
        io.files["old.jpg"] = original
        assertEquals(Exit.DENIED, photo("--out", "old.jpg"))
        assertContentEquals(original, io.files["old.jpg"])
        assertNull(sessions.active())
    }

    @Test fun aWriteFinishingAfterTheCallDeadlineCannotReplaceTheFile() = runTest {
        val original = byteArrayOf(9)
        io.files["old.jpg"] = original
        io.beforeReplace = { elapsedMs += CameraSessions.CALL_MS + 1 }
        assertEquals(Exit.UNAVAILABLE, photo("--out", "old.jpg"))
        assertContentEquals(original, io.files["old.jpg"])
        assertEquals(Exit.UNAVAILABLE, photo())
        assertEquals(setOf("old.jpg"), io.files.keys)
        assertNull(sessions.active())
    }
}
