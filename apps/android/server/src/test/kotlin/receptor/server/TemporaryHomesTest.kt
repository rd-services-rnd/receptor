package receptor.server

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TemporaryHomesTest {
    private class Homes : TemporaryHomes() {
        val home = createTestFolder("receptor-home")
        val library = createTestFolder("receptor-lib")
    }

    @Test fun `teardown removes every owned tree and leaves another fixture alone`() {
        val one = Homes()
        val other = Homes()
        try {
            one.home.resolve("tmp").mkdir()
            one.library.resolve("tool").writeText("test")
            one.deleteTestFolders()
            assertFalse(one.home.exists())
            assertFalse(one.library.exists())
            assertTrue(other.home.isDirectory)
            assertTrue(other.library.isDirectory)
        } finally {
            one.deleteTestFolders()
            other.deleteTestFolders()
        }
    }
}
