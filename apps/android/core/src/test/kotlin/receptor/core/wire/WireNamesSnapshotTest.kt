package receptor.core.wire

import kotlin.test.Test
import receptor.core.expected.ExpectedText

class WireNamesSnapshotTest {
    @Test fun `hello and frame encodings keep their wire values`() {
        val lines = mutableListOf<String>()
        lines += "${Wire.VERSION}:${Wire.OP_COMMAND}"
        for (text in listOf(null, "", "sample", "line\nnext", "\"\\", "日本語")) {
            lines += CodeCommandHello(Wire.VERSION, Wire.OP_COMMAND, listOf("status"), text).toJson()
            for (kind in listOf(Frame.OUT, Frame.ERR, Frame.EXIT, Frame.ASK_STDIN, Frame.STDIN_DATA, Frame.STDIN_END,
                Frame.FILE_OPEN, Frame.FILE_DATA, Frame.FILE_CLOSE)) {
                for (code in listOf(null, 0, 77)) {
                    lines += Wire.encode(Frame(t = kind, d = text, c = code, path = "output.bin"))
                }
            }
        }
        ExpectedText.requireMatch(this, "wire-frames.txt", lines.joinToString("\n", postfix = "\n"))
    }
}
