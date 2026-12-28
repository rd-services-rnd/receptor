package receptor.shell

import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RunAttributionTest {
    private val root: File = Files.createTempDirectory("receptor-attr").toFile()

    @AfterTest fun tearDown() {
        root.deleteRecursively()
    }

    private fun stat(pid: Int, ppid: Int, sid: Int, start: Long, state: Char = 'S') =
        ProcessStat(pid, state, ppid, sid, sid, start)

    @Test fun admitsDirectChildNestedDescendantAndReparentedGrandchildInSameSession() {
        val table = mutableMapOf(
            100 to stat(pid = 100, ppid = 1, sid = 100, start = 1_000L),
            101 to stat(pid = 101, ppid = 100, sid = 100, start = 1_005L),
            102 to stat(pid = 102, ppid = 101, sid = 100, start = 1_010L),
            103 to stat(pid = 103, ppid = 1, sid = 100, start = 1_020L),
        )
        val attribution = RunAttribution(expectedUid = 10_300, readStat = table::get)
        attribution.bindProcess(RunProcess(leaderPid = 100, startTimeTicks = 1_000L, isOwnSession = true))

        assertTrue(attribution.admits(10_300, 100))
        assertTrue(attribution.admits(10_300, 101))
        assertTrue(attribution.admits(10_300, 102))
        assertTrue(attribution.admits(10_300, 103))
    }

    @Test fun refusesWrongUidOtherSessionExitedProcessZombieAndPidReuse() {
        val table = mutableMapOf(
            100 to stat(pid = 100, ppid = 1, sid = 100, start = 1_000L),
            200 to stat(pid = 200, ppid = 1, sid = 200, start = 1_002L),
            201 to stat(pid = 201, ppid = 200, sid = 200, start = 1_005L),
            104 to stat(pid = 104, ppid = 100, sid = 100, start = 999L),
            105 to stat(pid = 105, ppid = 100, sid = 100, start = 1_010L, state = 'Z'),
        )
        val attribution = RunAttribution(expectedUid = 10_300, readStat = table::get)
        attribution.bindProcess(RunProcess(leaderPid = 100, startTimeTicks = 1_000L, isOwnSession = true))

        assertFalse(attribution.admits(10_301, 100))
        assertFalse(attribution.admits(10_300, 200))
        assertFalse(attribution.admits(10_300, 201))
        assertFalse(attribution.admits(10_300, 999))
        assertFalse(attribution.admits(10_300, 104))
        assertFalse(attribution.admits(10_300, 105))

        table[100] = stat(pid = 100, ppid = 1, sid = 100, start = 2_000L)
        table[106] = stat(pid = 106, ppid = 100, sid = 100, start = 2_005L)
        assertFalse(attribution.admits(10_300, 106))

        table[100] = stat(pid = 100, ppid = 1, sid = 100, start = 1_000L)
        table[107] = stat(pid = 107, ppid = 100, sid = 100, start = 1_020L)
        assertTrue(attribution.admits(10_300, 107))
        attribution.end()
        assertFalse(attribution.admits(10_300, 107))
    }

    @Test fun verifiesRealLinuxProcessesAcrossDescendantsReparentedGrandchildrenOverlapAndExit() {
        val uid = 10_300
        val outA = File(root, "pids-a.txt")
        val outB = File(root, "pids-b.txt")
        val release = File(root, "release")

        fun spawnSession(outFile: File): Pair<Process, RunAttribution> {
            val script = """
                /bin/sh -c '
                    echo "middle=${'$'}${'$'}" >> "${outFile.absolutePath}"
                    /bin/sh -c '\''
                        echo "grandchild=${'$'}${'$'}" >> "${outFile.absolutePath}"
                        while [ ! -f "${release.absolutePath}" ]; do sleep 0.05; done
                    '\'' &
                '
                /bin/sh -c '
                    echo "nested=${'$'}${'$'}" >> "${outFile.absolutePath}"
                    while [ ! -f "${release.absolutePath}" ]; do sleep 0.05; done
                ' &
                echo "leader=${'$'}${'$'}" >> "${outFile.absolutePath}"
                while [ ! -f "${release.absolutePath}" ]; do sleep 0.05; done
            """.trimIndent()
            val process = ProcessBuilder("setsid", "/bin/sh", "-c", script).start()
            val pid = process.pid().toInt()
            val start = ProcessStat.read(pid)?.startTimeTicks
            val attr = RunAttribution(expectedUid = uid)
            attr.bindProcess(RunProcess(pid, start, isOwnSession = true))
            return process to attr
        }

        val (procA, attrA) = spawnSession(outA)
        val (procB, attrB) = spawnSession(outB)
        try {
            fun readPids(file: File): Map<String, Int> {
                val deadline = System.currentTimeMillis() + 5_000L
                while (System.currentTimeMillis() < deadline) {
                    if (file.exists()) {
                        val map = file.readLines().mapNotNull { line ->
                            val parts = line.split('=')
                            if (parts.size == 2) parts[0] to parts[1].toIntOrNull() else null
                        }.mapNotNull { (k, v) -> v?.let { k to it } }.toMap()
                        if (setOf("leader", "middle", "nested", "grandchild").all { it in map }) return map
                    }
                    Thread.sleep(25)
                }
                error("timed out waiting for pids in $file")
            }

            val pidsA = readPids(outA)
            val pidsB = readPids(outB)

            val deadlineReparent = System.currentTimeMillis() + 5_000L
            while (System.currentTimeMillis() < deadlineReparent) {
                val gA = ProcessStat.read(pidsA.getValue("grandchild"))
                val gB = ProcessStat.read(pidsB.getValue("grandchild"))
                if (gA != null && gA.parentPid != pidsA.getValue("middle") && gB != null && gB.parentPid != pidsB.getValue("middle")) break
                Thread.sleep(25)
            }
            assertTrue(ProcessStat.read(pidsA.getValue("grandchild"))!!.parentPid != pidsA.getValue("middle"))
            assertTrue(ProcessStat.read(pidsB.getValue("grandchild"))!!.parentPid != pidsB.getValue("middle"))

            for (label in listOf("leader", "nested", "grandchild")) {
                val pidA = pidsA.getValue(label)
                assertTrue(attrA.admits(uid, pidA), "Run A should admit its own $label ($pidA)")
                assertFalse(attrB.admits(uid, pidA), "Run B must refuse Run A's $label ($pidA)")
                val pidB = pidsB.getValue(label)
                assertTrue(attrB.admits(uid, pidB), "Run B should admit its own $label ($pidB)")
                assertFalse(attrA.admits(uid, pidB), "Run A must refuse Run B's $label ($pidB)")
            }

            release.writeText("go")
            assertTrue(procA.waitFor(5, TimeUnit.SECONDS))
            assertTrue(procB.waitFor(5, TimeUnit.SECONDS))
            Thread.sleep(150)

            assertFalse(attrA.admits(uid, pidsA.getValue("nested")))
            assertFalse(attrB.admits(uid, pidsB.getValue("grandchild")))
            attrA.end()
            attrB.end()
            assertFalse(attrA.admits(uid, pidsA.getValue("leader")))
        } finally {
            release.writeText("go")
            procA.destroyForcibly()
            procB.destroyForcibly()
        }
    }

    @Test fun fallsBackToAncestorChainWhenSetsidIsNotUsed() {
        val table = mapOf(
            500 to stat(pid = 500, ppid = 10, sid = 10, start = 5_000L),
            501 to stat(pid = 501, ppid = 500, sid = 10, start = 5_010L),
            502 to stat(pid = 502, ppid = 501, sid = 10, start = 5_020L),
            600 to stat(pid = 600, ppid = 10, sid = 10, start = 5_005L),
        )
        val attribution = RunAttribution(expectedUid = 10_300, readStat = table::get)
        attribution.bindProcess(RunProcess(leaderPid = 500, startTimeTicks = 5_000L, isOwnSession = false))

        assertTrue(attribution.admits(10_300, 500))
        assertTrue(attribution.admits(10_300, 501))
        assertTrue(attribution.admits(10_300, 502))
        assertFalse(attribution.admits(10_300, 600))
    }
}
