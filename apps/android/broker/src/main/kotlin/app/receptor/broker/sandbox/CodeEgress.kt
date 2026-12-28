package app.receptor.broker.sandbox

import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import android.os.IBinder
import app.receptor.broker.modules.ModuleEndpoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonPrimitive
import receptor.core.net.EgressBlockReason
import receptor.core.policy.InternetAccess
import receptor.core.sandbox.SandboxAssignment
import receptor.core.sandbox.SandboxBinder
import receptor.core.sandbox.SandboxSlot
import receptor.core.wire.BrokerRequest
import receptor.core.wire.EgressHostCall
import receptor.core.wire.EgressLease
import receptor.core.wire.EgressPolicyReply
import receptor.core.wire.EgressReportPayload
import receptor.server.egress.EgressPolicyClient
import receptor.server.egress.EgressTracker
import java.util.concurrent.ConcurrentHashMap

internal class CodeEgress(private val app: BrokerApp) {
    private val operations = Mutex()
    private val leases = ConcurrentHashMap<SandboxSlot, Lease>()
    val tracker = EgressTracker(object : EgressPolicyClient by EgressPolicyClient.Closed {
        override suspend fun report(payload: EgressReportPayload) {
            val (slot, report) = EgressReportPayload.parse(payload.toWire())
            check(EgressRpc.report(app, BrokerRequest.EgressReport(slot, report)) == JsonPrimitive(true))
        }
    }, BrokerLog::recordFailure)

    suspend fun open(value: SandboxAssignment): IBinder? = operations.withLock {
        if (value.slot.hasInternet) return@withLock null
        val policy = policy(value)
        if (policy.toAccess() != InternetAccess.ALLOWED_SITES) {
            close(value)
            return@withLock null
        }
        val runtime = checkNotNull(app.modules.findCodeRuntime())
        val slot = checkNotNull(app.modules.findSlotEndpoint(value.slot))
        val current = leases[value.slot]
        if (current?.value == value && current.isLeaseActive()) {
            current.proxy?.takeIf { it.isBinderAlive }?.let { return@withLock it }
        }
        val lease = Lease(value, runtime, slot)
        leases[value.slot] = lease
        try {
            val result = app.moduleClient.callLease(runtime, EgressLease.toOpenJson(value), lease::receive)
            val proxy = checkNotNull(result.proxy)
            lease.proxy = proxy
            check(lease.isLeaseActive() && proxy.isBinderAlive)
            proxy
        } finally {
            if (lease.proxy == null || !lease.isLeaseActive()) closeLease(lease)
        }
    }

    private fun policy(value: SandboxAssignment): EgressPolicyReply {
        val request = BrokerRequest.EgressPolicy(value.slot, value.uid)
        return EgressPolicyReply.parse(EgressRpc.policy(app, request)).takeIf { it.assignment == value.id }
            ?: EgressPolicyReply.CLOSED
    }

    fun close(value: SandboxAssignment) {
        leases[value.slot]?.takeIf { it.value == value }?.let(::closeLease)
    }

    fun closeAll() = leases.values.forEach(::closeLease)

    fun closeObsolete() = leases.values.filterNot { it.isCurrent() }.forEach(::closeLease)

    private fun closeLease(lease: Lease) {
        if (!leases.remove(lease.value.slot, lease)) return
        app.scope.launch(Dispatchers.IO) {
            operations.withLock {
                if (leases[lease.value.slot]?.value == lease.value) return@withLock
                BrokerLog.catchAndRecordFailureRethrowingCancellation("Code egress lease close failed") {
                    val json = EgressLease(lease.value.slot, lease.value.id).toCloseJson()
                    val reply = app.moduleClient.callLease(lease.runtime, json)
                    check(EgressLease.parseReply(reply.json).isEmpty())
                }
            }
        }
    }

    private inner class Lease(val value: SandboxAssignment, val runtime: ModuleEndpoint, val slot: ModuleEndpoint) {
        var proxy: IBinder? = null

        fun isCurrent() = app.modules.findCodeRuntime() == runtime && app.modules.findSlotEndpoint(value.slot) == slot

        fun isLeaseActive() = leases[value.slot] === this && isCurrent() && policy(value).toAccess() == InternetAccess.ALLOWED_SITES

        suspend fun receive(call: EgressHostCall, json: String): String {
            if (call == EgressHostCall.REPORT) {
                val report = EgressLease.parseReport(json, value)
                if (leases[value.slot] !== this || report.payload.reachedMore != 0 || report.payload.blocked.any { it.tries != 1 }) {
                    check(EgressRpc.report(app, report) == JsonPrimitive(true))
                } else {
                    report.payload.reached.forEach { tracker.recordReached(value.slot, value.id, it.host, it.up, it.down) }
                    report.payload.blocked.forEach {
                        tracker.recordBlocked(value.slot, value.id, it.host, it.port,
                            it.parsedReason ?: EgressBlockReason.NOT_ALLOWED, app.prefs.ownerName)
                    }
                }
                return SandboxBinder.NO_ARGUMENTS
            }
            check(isLeaseActive())
            if (call == EgressHostCall.POLICY) {
                require(EgressLease.parseRequest(json).isEmpty())
                return policy(value).toWire().toString()
            }
            val ask = EgressLease.parseAsk(json, value)
            val active = tracker.currentCall(value.slot)
            val request = BrokerRequest.EgressAsk(value.slot, value.uid, ask.host, ask.port, active?.command, active?.callId)
            return EgressRpc.ask(app, request, value, ::isLeaseActive).toString()
        }
    }
}
