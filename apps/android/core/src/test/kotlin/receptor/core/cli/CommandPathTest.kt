package receptor.core.cli

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class CommandPathTest {
    @Test fun pathsKeepNormalisationAndTheCallerDirectoryRules() {
        assertEquals("/tmp/file", resolve("/tmp/one/../file", null, null))
        assertEquals("/work/file", resolve("../file", "/work/sub", null))
        assertEquals("/home/test/file", resolve("~/file", null, "/home/test"))
        assertEquals("/work/~", resolve("~", "/work", null))
        assertEquals("/work", resolve("", "/work", null))
        assertEquals("can't resolve ~ here", assertFailsWith<CommandFailure> { resolve("~/file", "/work", null) }.message)
        assertEquals("use an absolute path", assertFailsWith<CommandFailure> { resolve("relative", null, "/home/test") }.message)
    }

    private fun resolve(raw: String, directory: String?, homeDirectory: String?): String =
        CommandPath.parse(raw, ArgumentContext(directory, homeDirectory)).value
}
