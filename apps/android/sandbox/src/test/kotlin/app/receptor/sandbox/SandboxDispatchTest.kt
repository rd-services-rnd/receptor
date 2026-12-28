package app.receptor.sandbox

import kotlinx.serialization.SerializationException
import receptor.core.sandbox.CodeRunRequest
import receptor.core.sandbox.CodeSandboxLimits
import receptor.core.sandbox.SandboxBinder
import receptor.core.sandbox.SandboxCall
import java.io.Closeable
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SandboxDispatchTest {
    private class Fd : Closeable {
        var closes = 0

        override fun close() {
            closes++
        }
    }

    private class Attach(val isAlive: Boolean)

    private class Inbound(private val json: String?, val fd: Fd?, private val attach: Attach?) : SandboxInbound<Fd, Attach> {
        val reads = mutableListOf<String>()

        override fun enforceInterface() { reads += "interface" }

        override fun readJson(): String? = json.also { reads += "json" }

        override fun readFileDescriptor(): Fd? = fd.also { reads += "fd" }

        override fun readBinder(): Attach? = attach.also { reads += "binder" }
    }

    private class Answered(val call: SandboxCall, val json: String, val fd: Fd?, val attach: Attach?)

    private val failures = mutableListOf<String>()
    private val answered = mutableListOf<Answered>()
    private var response: (SandboxCall) -> SandboxAnswer = { SandboxAnswer.Accepted }
    private val baseUid = 10_002

    private val service = SandboxDispatch<Fd, Attach>(
        isCallerAdmitted = { it == baseUid },
        isBinderLive = { it.isAlive },
        answer = { call, json, fd, attach -> answered += Answered(call, json, fd, attach); response(call) },
        refusedCallerMessage = "caller refused",
        recordFailure = { failures += it },
    )

    private val codeRun = CodeRunRequest("ls", timeoutMs = 1_000).toJson()

    @Test fun aCodeThatIsNotASandboxCallIsLeftToTheBinder() {
        val inbound = Inbound("{}", Fd(), null)
        assertNull(service.dispatch(0, baseUid, inbound))
        assertNull(service.dispatch(99, baseUid, inbound))
        assertEquals(emptyList(), inbound.reads)
    }

    @Test fun onlyTheBaseAppIsAdmittedAndNothingIsReadFromAnyoneElse() {
        for (stranger in listOf(0, 10_001, 10_999)) {
            val fd = Fd()
            val inbound = Inbound("{}", fd, Attach(true))
            assertEquals(SandboxAnswer.Refused, service.dispatch(SandboxCall.USAGE.code, stranger, inbound))
            assertEquals(emptyList(), inbound.reads)
            assertEquals(0, fd.closes)
        }
        assertEquals(SandboxAnswer.Accepted, service.dispatch(SandboxCall.USAGE.code, baseUid, Inbound("{}", null, null)))
        assertEquals(SandboxCall.USAGE, answered.single().call)
        assertEquals(3, failures.count { it == "caller refused" })
    }

    @Test fun aRunReadsItsDescriptorThenTheAttachBinder() {
        val fd = Fd()
        val attach = Attach(true)
        val inbound = Inbound(codeRun, fd, attach)
        assertEquals(SandboxAnswer.Accepted, service.dispatch(SandboxCall.RUN.code, baseUid, inbound))
        assertEquals(listOf("interface", "json", "fd", "binder"), inbound.reads)
        assertEquals(0, fd.closes)
        assertTrue(answered.single().fd === fd && answered.single().attach === attach)
    }

    @Test fun aRunWithoutALiveAttachBinderIsRefusedAndItsDescriptorClosed() {
        for (attach in listOf(null, Attach(false))) {
            val fd = Fd()
            assertEquals(SandboxAnswer.Refused, service.dispatch(SandboxCall.RUN.code, baseUid, Inbound(codeRun, fd, attach)))
            assertEquals(1, fd.closes)
        }
        assertEquals(emptyList(), answered)
    }

    @Test fun otherCallsReadNoAttachBinder() {
        val inbound = Inbound("{}", null, Attach(true))
        assertEquals(SandboxAnswer.Accepted, service.dispatch(SandboxCall.USAGE.code, baseUid, inbound))
        assertEquals(listOf("interface", "json"), inbound.reads)
        val egress = Inbound("{}", null, Attach(true))
        service.dispatch(SandboxCall.EGRESS_ATTACH.code, baseUid, egress)
        assertEquals(listOf("interface", "json", "binder"), egress.reads)
    }

    @Test fun aMissingRequestStringBecomesNoArguments() {
        service.dispatch(SandboxCall.USAGE.code, baseUid, Inbound(null, null, null))
        assertEquals(SandboxBinder.NO_ARGUMENTS, answered.single().json)
    }

    @Test fun aCallThatNeedsADescriptorIsRefusedWithoutOne() {
        for (call in SandboxCall.entries.filter { it.takesFd }) {
            val inbound = Inbound(codeRun, null, Attach(true))
            assertEquals(SandboxAnswer.Refused, service.dispatch(call.code, baseUid, inbound), call.key)
        }
        assertEquals(emptyList(), answered)
    }

    @Test fun anOversizedRequestIsRefusedWithItsDescriptorClosed() {
        val big = """{"padding":"${"x".repeat(CodeSandboxLimits.REQUEST_MAX_BYTES)}"}"""
        val fd = Fd()
        assertEquals(SandboxAnswer.Refused, service.dispatch(SandboxCall.DISCARD_FILE.code, baseUid, Inbound(big, fd, null)))
        assertEquals(1, fd.closes)
        assertEquals(emptyList(), answered)
    }

    @Test fun everyFailureOfACallClosesItsDescriptorOnce() {
        val failures = listOf<() -> Nothing>(
            { throw IllegalArgumentException() },
            { throw SerializationException("bad") },
            { throw IOException() },
        )
        for (failure in failures) {
            response = { failure() }
            val fd = Fd()
            assertEquals(SandboxAnswer.Refused, service.dispatch(SandboxCall.RUN.code, baseUid, Inbound(codeRun, fd, Attach(true))))
            assertEquals(1, fd.closes)
        }
    }

    @Test fun anUnexpectedFailureClosesTheDescriptorAndReachesTheBinder() {
        response = { throw IllegalStateException() }
        val fd = Fd()
        assertFailsWith<IllegalStateException> { service.dispatch(SandboxCall.RUN.code, baseUid, Inbound(codeRun, fd, Attach(true))) }
        assertEquals(1, fd.closes)
    }

    @Test fun aRefusedOrCollidingAnswerClosesTheDescriptorAndAnAcceptedOneKeepsIt() {
        val cases = mapOf(
            SandboxAnswer.Refused to 1,
            SandboxAnswer.FileAlreadyExists to 1,
            SandboxAnswer.Accepted to 0,
            SandboxAnswer.AcceptedWithJson("{}") to 0,
        )
        for ((answer, closes) in cases) {
            response = { answer }
            val fd = Fd()
            assertEquals(answer, service.dispatch(SandboxCall.RUN.code, baseUid, Inbound(codeRun, fd, Attach(true))))
            assertEquals(closes, fd.closes, answer.toString())
        }
    }
}
