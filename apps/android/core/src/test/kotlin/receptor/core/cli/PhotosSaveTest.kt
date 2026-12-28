package receptor.core.cli

import kotlinx.coroutines.test.runTest
import receptor.core.Clock
import receptor.core.Exit
import receptor.core.files.PathKind
import receptor.core.files.PathKindResult
import receptor.core.audit.AuditLog
import receptor.core.audit.MemoryAuditStore
import receptor.core.files.AppDataDirs
import receptor.core.files.AppFolders
import receptor.core.policy.AgentMode
import receptor.core.policy.Answer
import receptor.core.policy.Policy
import receptor.core.policy.Sessions
import receptor.core.policy.Settings
import receptor.core.sandbox.SandboxAssignment
import receptor.core.sandbox.SandboxSlot
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals

class PhotosSaveTest {
    private val clock = Clock { 0 }
    private val audit = AuditLog(MemoryAuditStore(), clock)
    private val io = FakeIo(clock)
    private var kind = PathKind.FILE
    private val workspace = object : Io by io {
        override suspend fun readPathKind(path: String) = PathKindResult.Answered(kind)
    }
    private var mode = AgentMode.CAREFUL
    private var answer = Answer.DECLINED
    private var prompts = 0
    private var assignment: SandboxAssignment? = null
    private var writes = 0
    private val home = "/front/files/agents/a/home"
    private var actual = "$home/picture"
    private var size = 123L
    private val policy = Policy({ prompts++; answer }, Sessions(clock), object : Settings {
        override fun findAgent(connectionId: String) = mode.settings
        override fun isAgentPaused(connectionId: String) = false
    }, clock)
    private val registry = CommandRegistry({}, policy).apply {
        add(PhotosSave({ audit }, { AppFolders(AppDataDirs { if (SandboxSlot.findByPackage(it) == null) "/front" else "/$it" }) }, { assignment }) { source ->
            source.requireInsideHome(actual)
            source.requireSize(size)
            writes++
            PhotosSave.Saved("content://media/1", "picture.jpg", "image/jpeg", size)
        })
    }

    private suspend fun save(path: String = "$home/picture") =
        registry.dispatch(listOf("photos", "save", path, "--json"), Caller("a", "Agent", ""), workspace)

    @Test fun `missing photos are refused before asking the owner`() = runTest {
        kind = PathKind.MISSING
        assertEquals(Exit.FAILED, save())
        assertEquals(0, prompts)
        assertEquals(0, writes)
        assertContains(io.err.toString(), "No file or folder at $home/picture.")
    }

    @Test fun `a directory cannot be approved as a photo`() = runTest {
        kind = PathKind.FOLDER
        assertEquals(Exit.FAILED, save())
        assertEquals(0, prompts)
        assertEquals(0, writes)
    }

    @Test fun carefulAsksBeforeWritingAndReturnsThePublishedRow() = runTest {
        assertEquals(Exit.DENIED, save())
        assertEquals(0, writes)
        assertEquals("refused", audit.recent(1).single().outcome)
        answer = Answer.APPROVED
        assertEquals(Exit.OK, save())
        assertEquals(2, prompts)
        assertEquals(1, writes)
        assertEquals("""{"uri":"content://media/1","name":"picture.jpg","mimeType":"image/jpeg","sizeBytes":123}""", io.out.toString().trim())
        val entry = audit.recent(1).single()
        assertEquals("photos.save", entry.action)
        assertEquals("a", entry.actor)
        assertEquals("ok", entry.outcome)
    }

    @Test fun readOnlyRefusesAndTrustedCanSaveWithoutAPrompt() = runTest {
        mode = AgentMode.READ_ONLY
        assertEquals(Exit.DENIED, save())
        mode = AgentMode.TRUSTED
        assertEquals(Exit.OK, save())
        assertEquals(0, prompts)
        assertEquals(1, writes)
    }

    @Test fun sandboxCanOnlyPublishFromTheAssignedHome() = runTest {
        mode = AgentMode.TRUSTED
        assignment = SandboxAssignment(SandboxSlot.OFFLINE1, 10, "assigned")
        val own = "/${SandboxSlot.OFFLINE1.packageName}/files/home/file"
        val other = "/${SandboxSlot.OFFLINE2.packageName}/files/home/file"
        assertEquals(Exit.FAILED, save())
        assertEquals(Exit.FAILED, save(other))
        actual = other
        assertEquals(Exit.FAILED, save(own))
        actual = own
        assertEquals(Exit.OK, save(own))
        assertEquals(1, writes)
    }

    @Test fun rejectsOtherHomesEscapesAndInvalidSizes() = runTest {
        mode = AgentMode.TRUSTED
        assertEquals(Exit.USAGE, save(""))
        assertEquals(Exit.FAILED, save("$home/../../b/home/file"))
        assertEquals(Exit.FAILED, save("/sdcard/file"))
        actual = "$home-other/file"
        assertEquals(Exit.FAILED, save())
        actual = "$home/picture"
        for (invalid in listOf(0L, PhotosSave.MAX_BYTES + 1)) {
            size = invalid
            assertEquals(Exit.FAILED, save())
        }
        assertEquals(0, writes)
        assertEquals("failed", audit.recent(1).single().outcome)
    }
}
