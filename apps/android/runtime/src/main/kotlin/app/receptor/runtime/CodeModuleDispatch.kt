package app.receptor.runtime

import android.os.IBinder
import receptor.core.sandbox.SandboxAssignment
import receptor.core.wire.EgressLease
import receptor.core.sandbox.CodeRuntimeCall
import receptor.core.sandbox.SandboxBinder

internal interface CodeModuleInbound<B : Any> {
    fun enforceInterface()
    fun readJson(): String?
    fun readBinder(): B?
    fun hasTrailingData(): Boolean
}

internal interface LeaseHandler<B : Any> {
    fun open(value: SandboxAssignment, host: B): B
    fun close(key: EgressLease)
}

internal sealed interface CodeModuleAnswer {
    data class Opened<B : Any>(val callback: B) : CodeModuleAnswer
    data object Refused : CodeModuleAnswer
    data class Accepted(val json: String) : CodeModuleAnswer
}

internal class CodeModuleDispatch<B : Any>(
    private val isCallerAllowed: (Int) -> Boolean,
    private val isBinderLive: (B) -> Boolean,
    private val leases: LeaseHandler<B>,
    private val recordFailure: (String) -> Unit,
) {
    fun dispatch(code: Int, callerUid: Int, inbound: CodeModuleInbound<B>): CodeModuleAnswer? {
        if (code !in IBinder.FIRST_CALL_TRANSACTION..IBinder.LAST_CALL_TRANSACTION) return null
        if (!isCallerAllowed(callerUid)) {
            recordFailure("Code module call refused from an app that is not the base app")
            return CodeModuleAnswer.Refused
        }
        inbound.enforceInterface()
        return when (CodeRuntimeCall.find(code)) {
            CodeRuntimeCall.OPEN_EGRESS_LEASE -> lease(inbound, open = true)
            CodeRuntimeCall.CLOSE_EGRESS_LEASE -> lease(inbound, open = false)
            null -> refuse("Code module call refused")
        }
    }

    private fun lease(inbound: CodeModuleInbound<B>, open: Boolean): CodeModuleAnswer = try {
        val json = requireNotNull(inbound.readJson())
        if (open) {
            val value = EgressLease.parseOpen(json)
            val host = requireNotNull(inbound.readBinder())
            require(!inbound.hasTrailingData() && isBinderLive(host))
            CodeModuleAnswer.Opened(leases.open(value, host))
        } else {
            require(!inbound.hasTrailingData())
            leases.close(EgressLease.parseClose(json))
            CodeModuleAnswer.Accepted(SandboxBinder.NO_ARGUMENTS)
        }
    } catch (_: Exception) {
        refuse("Code egress lease refused")
    }

    private fun refuse(message: String): CodeModuleAnswer {
        recordFailure(message)
        return CodeModuleAnswer.Refused
    }
}
