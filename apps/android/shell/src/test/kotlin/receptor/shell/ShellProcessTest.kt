package receptor.shell

import kotlinx.coroutines.runBlocking
import receptor.core.testIds
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class ShellProcessTest {
    private val root = Files.createTempDirectory("shell-process").toFile()
    private val config = ShellConfig("/bin/sh", root, root, "/usr/bin:/bin")
    private val shell = Shell(config, testIds()) { error(it) }
    private lateinit var leader: ProcessHandle

    @AfterTest fun cleanUp() {
        if (::leader.isInitialized && leader.isAlive) {
            leader.descendants().forEach { it.destroyForcibly() }
            leader.destroyForcibly()
        }
        root.deleteRecursively()
    }

    private fun capture(process: RunProcess) {
        leader = ProcessHandle.of(process.leaderPid.toLong()).orElseThrow()
    }

    private fun reject(process: RunProcess) {
        capture(process)
        error("Start rejected")
    }

    @Test fun aFailedStartStopsTheForegroundProcess() = runBlocking {
        assertFailsWith<IllegalStateException> {
            shell.run("exec sleep 15", emptyMap(), 10_000, onProcessStarted = ::reject)
        }
        assertFalse(leader.isAlive)
    }

    @Test fun aFailedStartStopsTheBackgroundProcess() = runBlocking {
        assertFailsWith<IllegalStateException> {
            shell.startJob("exec sleep 15", emptyMap(), 10_000, null, this, onProcessStarted = ::reject)
        }
        assertFalse(leader.isAlive)
    }

    @Test fun aFailedTickStopsTheForegroundProcess() = runBlocking {
        assertFailsWith<IllegalStateException> {
            shell.run("exec sleep 15", emptyMap(), 10_000, onTick = { error("Tick failed") }, onProcessStarted = ::capture)
        }
        assertFalse(leader.isAlive)
    }
}
