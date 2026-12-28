package app.receptor.runtime

import android.os.IBinder
import receptor.core.sandbox.SandboxAssignment
import receptor.core.wire.EgressLease
import receptor.core.sandbox.CodeRuntimeCall
import receptor.core.sandbox.SandboxSlot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CodeModuleServiceTest {
    private var enforced = false
    private var live = true
    private var trailing = false
    private var json: String? = "{}"
    private val inbound = object : CodeModuleInbound<String> {
        override fun enforceInterface() { enforced = true }
        override fun readJson() = json
        override fun readBinder() = "callback"
        override fun hasTrailingData() = trailing
    }
    private val failures = mutableListOf<String>()

    private var opened: SandboxAssignment? = null
    private val leases = object : LeaseHandler<String> {
        override fun open(value: SandboxAssignment, host: String): String {
            assertEquals("callback", host)
            opened = value
            return "proxy"
        }

        override fun close(key: EgressLease) {
            if (opened?.let(key::matches) == true) opened = null
        }
    }

    @Test fun leaseIsScopedToOneOfflineAssignmentAndRequiresALiveBroker() {
        val value = SandboxAssignment(SandboxSlot.OFFLINE1, 11001, "active")
        fun open(uid: Int = 10001) = dispatch.dispatch(CodeRuntimeCall.OPEN_EGRESS_LEASE.code, uid, inbound)
        fun close(id: String) {
            json = EgressLease(value.slot, id).toCloseJson()
            assertEquals(CodeModuleAnswer.Accepted("{}"), dispatch.dispatch(CodeRuntimeCall.CLOSE_EGRESS_LEASE.code, 10001, inbound))
        }
        json = EgressLease.toOpenJson(value.copy(slot = SandboxSlot.ONLINE1))
        assertEquals(CodeModuleAnswer.Refused, open())
        json = EgressLease.toOpenJson(value)
        assertEquals(CodeModuleAnswer.Refused, open(20001))
        live = false
        assertEquals(CodeModuleAnswer.Refused, open())
        live = true
        trailing = true
        assertEquals(CodeModuleAnswer.Refused, open())
        assertNull(opened)
        trailing = false
        assertEquals(CodeModuleAnswer.Opened("proxy"), open())
        assertEquals(value, opened)
        close("previous")
        assertEquals(value, opened)
        close(value.id)
        assertNull(opened)
    }

    private val dispatch = CodeModuleDispatch({ it == 10001 }, { live }, leases) { failures.add(it) }

    @Test fun onlyBrokerCallsReadTheParcel() {
        assertNull(dispatch.dispatch(IBinder.INTERFACE_TRANSACTION, 10001, inbound))
        assertEquals(CodeModuleAnswer.Refused, dispatch.dispatch(CodeRuntimeCall.CLOSE_EGRESS_LEASE.code, 20001, inbound))
        assertFalse(enforced)
        assertEquals(CodeModuleAnswer.Refused, dispatch.dispatch(1, 10001, inbound))
        assertTrue(enforced)
    }

    @Test fun codesWithNoCallAreRefusedEvenForTheBroker() {
        json = "{}"
        for (code in listOf(1) + (100..105)) {
            assertEquals(CodeModuleAnswer.Refused, dispatch.dispatch(code, 10001, inbound))
        }
    }
}
