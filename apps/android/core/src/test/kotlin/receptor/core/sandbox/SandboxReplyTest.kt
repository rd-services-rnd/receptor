package receptor.core.sandbox

import kotlin.test.Test
import kotlin.test.assertEquals

class SandboxReplyTest {
    @Test fun anAcceptedCodeIsAcceptedForEveryCall() {
        SandboxCall.entries.forEach { assertEquals(SandboxReply.Accepted, SandboxReply.read(it, SandboxBinder.ACCEPTED), it.key) }
    }

    @Test fun aRefusedCodeIsAFailureNotAnUnavailableSandbox() {
        SandboxCall.entries.forEach { assertEquals(SandboxReply.Failed, SandboxReply.read(it, SandboxBinder.REFUSED), it.key) }
        assertEquals(SandboxReply.Failed, SandboxReply.read(SandboxCall.RUN, 99))
    }

    @Test fun onlyAWriteFileReplyCanBeACollision() {
        SandboxCall.entries.forEach {
            val expected = if (it == SandboxCall.WRITE_FILE) SandboxReply.FileCollision else SandboxReply.Failed
            assertEquals(expected, SandboxReply.read(it, SandboxBinder.FILE_ALREADY_EXISTS), it.key)
        }
    }

    @Test fun theTwoRefusalsKeepTheContractsNames() {
        assertEquals("failed", SandboxReply.Failed.key)
        assertEquals("unavailable", SandboxReply.Unavailable.key)
    }
}
