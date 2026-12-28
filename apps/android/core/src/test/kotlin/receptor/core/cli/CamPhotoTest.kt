package receptor.core.cli

import kotlinx.coroutines.test.runTest
import receptor.core.Clock
import receptor.core.Exit
import receptor.core.audit.AuditLog
import receptor.core.audit.MemoryAuditStore
import receptor.core.policy.AgentMode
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
    private var revoked = false
    private val captures = mutableListOf<CamPhoto.Lens>()
    private var prompts = 0
    private var answer = Answer.APPROVED
    private val policy = Policy({
        prompts++
        answer
    }, Sessions(clock), object : Settings {
        override fun findAgent(connectionId: String) = mode.settings
        override fun isAgentPaused(connectionId: String) = paused
    }, clock)
    private val camera = CamPhoto({ audit }, { "id" }, { call, lens ->
        assertEquals("agent", call.caller.connectionId)
        assertEquals(receptor.core.policy.CameraAccess.forAgent(mode.settings), call.cameraAccess)
        captures += lens
        CamPhoto.Photo(byteArrayOf(1, 2), 640, 480)
    }, { if (revoked) throw Reasons.fail(Reason.ABILITY_OFF, "Camera is off.") })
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

    @Test fun modesThatCanActMayTakePhotosAndAskMeFirstStillAsks() = runTest {
        for (candidate in AgentMode.entries - AgentMode.READ_ONLY) {
            mode = candidate
            prompts = 0
            assertEquals(Exit.OK, photo(), mode.label)
            assertEquals(if (mode == AgentMode.ASK_ME_FIRST) 1 else 0, prompts, mode.label)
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

    @Test fun eachPhotoNeedsItsOwnAnswerEvenWithBatchApproval() = runTest {
        mode = AgentMode.ASK_ME_FIRST
        val caller = Caller("agent", "Agent", "gateway", preApproved = mutableSetOf())
        val step = Call(camera, Args.parse(emptyList(), camera.allOptions()), caller, io, emptyList(), {})
        assertEquals(null, policy.askBatch(step, listOf(step, step)))
        assertEquals(0, prompts)
        caller.preApproved?.add(Policy.commandLine(step))
        assertEquals(Exit.OK, commands.dispatch(listOf("cam", "photo"), caller, io))
        answer = Answer.DECLINED
        assertEquals(Exit.DENIED, commands.dispatch(listOf("cam", "photo"), caller, io))
        assertEquals(2, prompts)
        assertEquals(1, captures.size)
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
        assertEquals("failed", audit.recent(1).single().outcome)
    }
}
