package receptor.shell

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class LeaderPidTest {
    @Test fun readsAndroidProcessesWithoutTheJavaPidMethod() {
        assertEquals(6170, AndroidProcess("Process[pid=6170, hasExited=false]").leaderPid())
        assertEquals(6170, AndroidProcess("Process[pid=6170 ,hasExited=true, exitcode=0]").leaderPid())
    }

    @Test fun rejectsUnknownOrUnsafeProcessIds() {
        for (text in listOf("unknown", "Process[pid=1,", "Process[pid=0,", "Process[pid=-2,", "Process[pid=42x,", "Process[pid=9999999999,")) {
            assertFailsWith<IllegalStateException> { AndroidProcess(text).leaderPid() }
        }
    }

    private class AndroidProcess(private val description: String) : Process() {
        override fun toString() = description
        override fun getInputStream() = error("unused")
        override fun getErrorStream() = error("unused")
        override fun getOutputStream() = error("unused")
        override fun waitFor() = error("unused")
        override fun exitValue() = error("unused")
        override fun destroy() = Unit
    }
}
