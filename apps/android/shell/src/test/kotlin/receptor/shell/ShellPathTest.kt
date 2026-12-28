package receptor.shell

import receptor.core.testIds
import kotlinx.coroutines.test.runTest
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

class ShellPathTest {
    private val root: File = Files.createTempDirectory("receptor-path").toFile()
    private val home = File(root, "home")
    private val bundled = File(root, "bin")

    @AfterTest fun deleteRoot() {
        root.deleteRecursively()
    }

    private fun script(dir: File, name: String, says: String) = File(dir.apply { mkdirs() }, name).apply {
        writeText("#!/bin/sh\necho $says\n")
        setExecutable(true)
    }

    @Test fun theAgentsBinFolderComesAfterTheBundledAndSystemFolders() {
        assertEquals(
            listOf(bundled.absolutePath, "/system/bin", "/system/xbin", "/product/bin", "/vendor/bin", File(home, "bin").absolutePath),
            ShellPath.build(bundled, home).split(':'),
        )
    }

    @Test fun aReceptorPlantedInTheAgentsBinFolderDoesNotShadowTheBundledOne() = runTest {
        script(bundled, "receptor", "bundled")
        script(File(home, "bin"), "receptor", "planted")
        val path = ShellPath.build(bundled, home) + ":/usr/bin:/bin"
        val shell = Shell(ShellConfig("/bin/sh", home, File(home, "tmp"), path), ids = testIds()) {}
        assertEquals("bundled", shell.run("receptor", emptyMap(), 10_000).output.trim())
    }

    @Test fun theShellRestoresTheBundledLinksBeforeEveryProcess() = runTest {
        var restored = 0
        val shell = Shell(ShellConfig("/bin/sh", home, File(home, "tmp"), "/usr/bin:/bin", restoreBundledBinaries = { restored++ }), ids = testIds()) {}
        shell.run("true", emptyMap(), 10_000)
        assertEquals(1, restored)
        shell.startJob("true", emptyMap(), 10_000, null, backgroundScope)
        assertEquals(2, restored)
    }
}
