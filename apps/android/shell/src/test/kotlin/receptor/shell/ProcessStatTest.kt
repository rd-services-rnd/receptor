package receptor.shell

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProcessStatTest {
    @Test fun parsesStatIncludingSpacesAndParenthesesInCommandName() {
        val line = "4210 (my (weird) proc 1) S 4200 4210 4210 0 -1 4194304 10 0 0 0 0 0 0 0 20 0 1 0 987654 1024 12 0 0 0"
        val stat = ProcessStat.parse(line)
        assertNotNull(stat)
        assertEquals(4210, stat.pid)
        assertEquals('S', stat.state)
        assertEquals(4200, stat.parentPid)
        assertEquals(4210, stat.processGroupId)
        assertEquals(4210, stat.sessionId)
        assertEquals(987654L, stat.startTimeTicks)
        assertFalse(stat.isZombie)
    }

    @Test fun detectsZombieStateAndRefusesMalformedStatLines() {
        val zombie = ProcessStat.parse("77 (defunct) Z 1 77 77 0 -1 0 0 0 0 0 0 0 0 0 20 0 1 0 555 0")
        assertNotNull(zombie)
        assertTrue(zombie.isZombie)

        assertNull(ProcessStat.parse(""))
        assertNull(ProcessStat.parse("123 no-parens S 1 1 1"))
        assertNull(ProcessStat.parse("123 (short) S 1 2 3"))
        assertNull(ProcessStat.parse("-5 (bad) S 1 2 3 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 100"))
    }

    @Test fun readsLiveCurrentProcessStatFromProc() {
        val pid = ProcessHandle.current().pid().toInt()
        val stat = ProcessStat.read(pid)
        assertNotNull(stat)
        assertEquals(pid, stat.pid)
        assertTrue(stat.startTimeTicks > 0L)
        assertFalse(stat.isZombie)
    }

    @Test fun refusesMismatchedPidInProcFile() {
        val fakeProc = Files.createTempDirectory("receptor-proc").toFile()
        try {
            File(fakeProc, "500").mkdirs()
            File(fakeProc, "500/stat").writeText("501 (wrong) S 1 501 501 0 -1 0 0 0 0 0 0 0 0 0 20 0 1 0 1000 0")
            assertNull(ProcessStat.read(500, fakeProc))
        } finally {
            fakeProc.deleteRecursively()
        }
    }
}
