package receptor.shell

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.files.ViewOutcome
import receptor.core.mcp.ViewInput
import java.io.File
import java.nio.file.Files
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.channels.FileChannel
import java.nio.channels.ServerSocketChannel
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class FileViewTest {
    private val root: File = Files.createTempDirectory("receptor-file-view").toFile()
    private val home = File(root, "home").apply { mkdirs() }
    private val tmp = File(root, "tmp").apply { mkdirs() }
    private val opened = mutableListOf<File>()
    private val view = buildView { file ->
        opened += file
        RegularFileOpener.CHECK_THEN_OPEN.openRegular(file)
    }

    private fun buildView(regularFiles: RegularFileOpener) = FileView(
        images = object : ImageCodec {
            override fun render(channel: FileChannel, maxPx: Int, crop: IntArray?): RenderedImage? = null
        },
        home = home,
        roots = FileRoots(home, tmp),
        regularFiles = regularFiles,
    )

    @AfterTest fun deleteRoot() {
        root.deleteRecursively()
    }

    private fun show(path: String, shownBy: FileView = view): ShownFile {
        val input = ViewInput.parse(buildJsonObject { put("path", path) }) {}
        return shownBy.show(shownBy.resolve(input.path), input)
    }

    @Test fun aSocketIsRefusedBeforeImageDecoding() {
        val path = File(home, "image.png")
        ServerSocketChannel.open(StandardProtocolFamily.UNIX).use { listener ->
            listener.bind(UnixDomainSocketAddress.of(path.toPath()))
            assertIs<ViewOutcome.Unreadable>(show(path.path).outcome)
        }
    }

    @Test fun aFifoIsRefusedWithoutWaitingForAWriter() {
        val fifo = File(home, "note.txt")
        assertEquals(0, ProcessBuilder("mkfifo", fifo.path).start().waitFor())
        assertIs<ViewOutcome.Unreadable>(show(fifo.path).outcome)
    }

    @Test fun aRegularTextFileIsShownFromOneOpen() {
        val note = File(home, "note.txt").apply { writeText("hello\n") }
        val shown = show(note.path)
        assertIs<ViewOutcome.Text>(shown.outcome)
        assertEquals("hello\n", shown.bytes.toString(Charsets.UTF_8))
        assertEquals(listOf(note.canonicalFile), opened)
    }

    @Test fun aFileTheRegularFileDoorRefusesIsUnreadable() {
        val note = File(home, "note.txt").apply { writeText("hello\n") }
        assertIs<ViewOutcome.Unreadable>(show(note.path, buildView { null }).outcome)
    }
}
