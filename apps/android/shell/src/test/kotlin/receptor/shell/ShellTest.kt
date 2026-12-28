package receptor.shell

import kotlinx.coroutines.runBlocking
import receptor.core.testIds
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class ShellTest {
    private val root: File = Files.createTempDirectory("receptor-shell-test").toFile()
    private val home = File(root, "home").apply { mkdirs() }
    private val config = ShellConfig("/bin/sh", home, File(root, "tmp"), "/usr/bin:/bin")

    @AfterTest fun deleteRoot() {
        root.deleteRecursively()
    }

    @Test fun aNormalCommandReturnsItsOutput() = runBlocking {
        val shell = Shell(config, testIds()) {}
        val result = shell.run("echo hello", emptyMap(), 5_000)
        assertEquals(0, result.exitCode)
        assertEquals("hello\n", result.output)
        assertFalse(result.truncated)
    }

    @Test fun aRefusedLogReturnsTheProcessResultWithoutOutput() = runBlocking {
        val failures = mutableListOf<String>()
        val shell = Shell(config, testIds(), regularFiles = { null }, recordFailure = failures::add)
        val result = shell.run("exit 7", emptyMap(), 5_000)
        assertEquals(7, result.exitCode)
        assertEquals("", result.output)
        assertFalse(result.truncated)
        assertEquals(listOf("Shell log is not a readable regular file"), failures)
    }

    @Test fun expiredJobsLeaveLinkedFilesIntact() {
        val job = config.folders.jobsDir.resolve("expired").apply { mkdirs() }
        job.resolve("exit").writeText("0")
        val outside = root.resolve("outside").apply { mkdir() }
        val kept = outside.resolve("kept").apply { writeText("safe") }
        Files.createSymbolicLink(job.resolve("link").toPath(), outside.toPath())
        check(job.setLastModified(1))
        Shell(config, testIds()) { error(it) }.deleteExpired()
        assertFalse(job.exists())
        assertEquals("safe", kept.readText())
    }
}
