package receptor.core.wire

import kotlin.test.Test
import kotlin.test.assertEquals

class FrameTest {
    @Test
    fun `socket frames keep their wire types`() {
        assertEquals(
            listOf("err", "exit", "out", "stdin", "in", "eof", "fopen", "fdata", "fclose", "pathkind", "kind"),
            listOf(Frame.ERR, Frame.EXIT, Frame.OUT, Frame.ASK_STDIN, Frame.STDIN_DATA, Frame.STDIN_END,
                Frame.FILE_OPEN, Frame.FILE_DATA, Frame.FILE_CLOSE, Frame.ASK_PATH_KIND, Frame.PATH_KIND),
        )
    }

    @Test
    fun `path kind answers keep their wire names`() {
        assertEquals(
            listOf("file", "folder", "missing", "other"),
            listOf(Wire.PATH_KIND_FILE, Wire.PATH_KIND_FOLDER, Wire.PATH_KIND_MISSING, Wire.PATH_KIND_OTHER),
        )
    }

    @Test
    fun `the question about a path and its answer round-trip through the wire`() {
        val question = Wire.decodeFrame(Wire.encode(Frame(Frame.ASK_PATH_KIND, path = "/data/x y/\"z\".txt")))
        assertEquals(Frame.ASK_PATH_KIND, question.t)
        assertEquals("/data/x y/\"z\".txt", question.path)
        val answer = Wire.decodeFrame(Wire.encode(Frame(Frame.PATH_KIND, d = Wire.PATH_KIND_FOLDER)))
        assertEquals(Frame.PATH_KIND, answer.t)
        assertEquals("folder", answer.d)
    }
}
