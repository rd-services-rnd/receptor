package app.receptor.broker

import app.receptor.broker.commands.InProcessIo
import app.receptor.broker.connection.SocketIo
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.test.runTest
import receptor.core.Clock
import receptor.core.Exit
import receptor.core.audit.AuditLog
import receptor.core.audit.MemoryAuditStore
import receptor.core.cli.Caller
import receptor.core.cli.CamPhoto
import receptor.core.cli.CommandRegistry
import receptor.core.cli.Gate
import receptor.core.cli.Io
import receptor.core.policy.CameraSessions
import receptor.core.wire.CommandInput
import receptor.core.wire.Frame
import receptor.shell.ShellFolders
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CameraDeliveryTest {
    private val clock = Clock { 0 }
    private var now = 0L
    private val sessions = CameraSessions { now }
    private val log = AuditLog(MemoryAuditStore(), clock)

    private enum class Decision(val code: Int) { END(Exit.DENIED), LATE(Exit.UNAVAILABLE), SAVE(Exit.OK) }

    private suspend fun take(io: Io, path: String, decision: Decision, staged: () -> Unit) {
        var checks = 0
        val registry = CommandRegistry({}, Gate { sessions.reserve(it); null })
        registry.add(CamPhoto({ log }, { "id" }, { _, _ -> CamPhoto.Photo("new".toByteArray(), 1, 1) }, {
            if (++checks == 2) {
                staged()
                when (decision) {
                    Decision.END -> sessions.end(sessions.requireSession(it))
                    Decision.LATE -> now += CameraSessions.CALL_MS + 1
                    Decision.SAVE -> Unit
                }
            }
        }, sessions))
        val result = registry.dispatch(listOf("cam", "photo", "--out", path), Caller("agent", "Agent", ""), io)
        assertEquals(2, checks)
        assertEquals(decision.code, result)
        if (decision == Decision.SAVE) {
            val session = requireNotNull(sessions.active())
            assertEquals(1, session.count)
            sessions.end(session)
        } else assertNull(sessions.active())
    }

    @Test fun onlyACommittedPhotoReplacesTheFileAndNoTemporaryFileRemains() = runTest {
        val home = createTempDirectory().toFile()
        try {
            val io = InProcessIo(ByteArrayOutputStream(), null, ShellFolders(home, home), clock) { error(it) }
            for (decision in Decision.entries) for (exists in listOf(false, true)) {
                val target = File(home, "photo.jpg")
                if (exists) target.writeText("old")
                val original = if (exists) "old" else null
                fun contents() = target.takeIf { it.exists() }?.readText()
                take(io, target.path, decision) {
                    assertEquals(original, contents())
                    assertEquals("new", home.listFiles()!!.single { it != target }.readText())
                }
                assertEquals(if (decision == Decision.SAVE) "new" else original, contents())
                if (target.exists()) assertTrue(target.delete())
                assertTrue(home.listFiles()!!.isEmpty())
            }
        } finally {
            home.deleteRecursively()
        }
    }

    @Test fun sharedStorageWaitsForStagingBeforeTheFinalDecision() = runTest {
        val path = "/sdcard/Download/photo.jpg"
        for (decision in Decision.entries) {
            val frames = mutableListOf<Frame>()
            val inbox = Channel<CommandInput>(Channel.UNLIMITED)
            val io = SocketIo({ frame ->
                frames += frame
                when (frame.t) {
                    Frame.FILE_CLOSE -> inbox.send(CommandInput.PhotoReady)
                    Frame.PHOTO_COMMIT -> inbox.send(CommandInput.PhotoSaved)
                }
            }, inbox, null, null, clock, { error(it) })
            take(io, path, decision) {
                assertEquals(Frame(Frame.PHOTO_STAGE, path = path), frames.first())
                assertEquals(Frame.FILE_CLOSE, frames.last().t)
            }
            val answer = if (decision == Decision.SAVE) Frame.PHOTO_COMMIT else Frame.PHOTO_DISCARD
            assertEquals(listOf(Frame.PHOTO_STAGE, Frame.FILE_DATA, Frame.FILE_CLOSE, answer),
                frames.map { it.t }.filterNot { it == Frame.OUT || it == Frame.ERR })
        }
    }
}
