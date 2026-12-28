package app.receptor.sandbox

import kotlinx.serialization.SerializationException
import receptor.core.sandbox.SandboxBinder
import receptor.core.sandbox.SandboxCall
import receptor.core.sandbox.SandboxCallRules
import java.io.Closeable
import java.io.IOException

internal interface SandboxInbound<F : Closeable, B : Any> {
    fun enforceInterface()

    fun readJson(): String?

    fun readFileDescriptor(): F?

    fun readBinder(): B?
}

internal class SandboxDispatch<F : Closeable, B : Any>(
    private val isCallerAdmitted: (Int) -> Boolean,
    private val isBinderLive: (B) -> Boolean,
    private val answer: (SandboxCall, String, F?, B?) -> SandboxAnswer,
    private val refusedCallerMessage: String,
    private val recordFailure: (String) -> Unit,
) {
    fun dispatch(code: Int, callerUid: Int, inbound: SandboxInbound<F, B>): SandboxAnswer? {
        val call = SandboxCall.find(code) ?: return null
        if (!isCallerAdmitted(callerUid)) {
            recordFailure(refusedCallerMessage)
            return SandboxAnswer.Refused
        }
        inbound.enforceInterface()
        val json = inbound.readJson() ?: SandboxBinder.NO_ARGUMENTS
        val fd = if (call.takesFd) inbound.readFileDescriptor() else null
        return try {
            answerOwningTheDescriptor(call, json, fd, if (SandboxCallRules.takesBinder(call)) inbound.readBinder() else null)
        } catch (e: IllegalArgumentException) {
            refuse("Sandbox call input refused", fd)
        } catch (e: SerializationException) {
            refuse("Sandbox call input refused", fd)
        } catch (e: IOException) {
            refuse("Sandbox call failed", fd)
        } catch (e: RuntimeException) {
            fd?.close()
            throw e
        }
    }

    private fun answerOwningTheDescriptor(call: SandboxCall, json: String, fd: F?, attach: B?): SandboxAnswer {
        if (call.takesFd && fd == null) return refuse("Sandbox call refused without its descriptor", null)
        if (SandboxCallRules.takesAttach(call) && (attach == null || !isBinderLive(attach))) return refuse("Sandbox run refused without a live attach binder", fd)
        SandboxCallRules.requireRequestFits(json)
        val answered = answer(call, json, fd, attach)
        if (answered == SandboxAnswer.Refused || answered == SandboxAnswer.FileAlreadyExists) fd?.close()
        return answered
    }

    private fun refuse(message: String, fd: F?): SandboxAnswer {
        recordFailure(message)
        fd?.close()
        return SandboxAnswer.Refused
    }
}
