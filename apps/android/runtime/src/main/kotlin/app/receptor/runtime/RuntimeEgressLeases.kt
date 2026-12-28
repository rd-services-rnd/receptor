package app.receptor.runtime

import android.os.IBinder
import android.os.Parcel
import receptor.core.modules.ModuleProtocol
import receptor.core.policy.InternetAccess
import receptor.core.sandbox.SandboxAssignment
import receptor.core.sandbox.SandboxBinder
import receptor.core.sandbox.SandboxSlot
import receptor.core.wire.BrokerRequest
import receptor.core.wire.EgressAskOutcome
import receptor.core.wire.EgressAskReply
import receptor.core.wire.EgressHostCall
import receptor.core.wire.EgressLease
import receptor.core.wire.EgressPolicyReply
import receptor.core.wire.EgressReportPayload
import receptor.server.egress.EgressPolicyClient
import receptor.server.egress.EgressProxyHandler
import receptor.server.egress.EgressTracker

internal class RuntimeEgressLeases(private val app: RuntimeApp) : LeaseHandler<IBinder> {
    private val leases = mutableMapOf<SandboxSlot, Lease>()

    @Synchronized
    override fun open(value: SandboxAssignment, host: IBinder): IBinder {
        require(!value.slot.hasInternet && app.packageManager.getPackageUid(value.slot.packageName, 0) == value.uid)
        val current = leases[value.slot]
        if (current?.value == value && current.host == host) return current.callback
        val lease = Lease(value, host)
        host.linkToDeath(lease, 0)
        leases.put(value.slot, lease)?.revoke()
        return lease.callback
    }

    @Synchronized
    override fun close(key: EgressLease) {
        val lease = leases[key.slot] ?: return
        if (key.matches(lease.value)) remove(lease)
    }

    @Synchronized
    fun closeAll() {
        leases.values.toList().forEach(::remove)
    }

    @Synchronized
    private fun remove(lease: Lease) {
        if (leases.remove(lease.value.slot, lease)) lease.revoke()
    }

    private inner class Lease(val value: SandboxAssignment, val host: IBinder) : IBinder.DeathRecipient, EgressPolicyClient {
        @Volatile private var revoked = false
        private val handler = EgressProxyHandler(this, EgressTracker(this, RuntimeLog::recordFailure), RuntimeLog::recordFailure)
        val callback = EgressCallbackBinder(app, value.slot, app.scope, handler) { uid -> isLive() && uid == value.uid }

        private fun isLive() = !revoked && host.isBinderAlive

        override fun binderDied() = remove(this)

        fun revoke() {
            revoked = true
            handler.revoke()
            RuntimeLog.runOrLetRecorderHandleFailure("Egress lease death removal failed") { host.unlinkToDeath(this, 0) }
        }

        override suspend fun fetchPolicy(slot: SandboxSlot, uid: Int): EgressPolicyReply {
            if (!isLive() || slot != value.slot || uid != value.uid) return EgressPolicyReply.CLOSED
            val policy = EgressPolicyReply.parse(call(EgressHostCall.POLICY, SandboxBinder.NO_ARGUMENTS))
            return policy.takeIf { isLive() && it.assignment == value.id && it.toAccess() == InternetAccess.ALLOWED_SITES }
                ?: EgressPolicyReply.CLOSED
        }

        override suspend fun askSite(slot: SandboxSlot, uid: Int, host: String, port: Int, command: String?, callId: String?): EgressAskOutcome {
            if (!isLive() || slot != value.slot || uid != value.uid) return EgressAskOutcome.UNAVAILABLE
            val request = BrokerRequest.EgressAsk(slot, uid, host, port, command, callId)
            val answer = EgressAskReply.parse(call(EgressHostCall.ASK, EgressLease.toAskJson(request)))
            return if (isLive()) answer.toOutcome() else EgressAskOutcome.UNAVAILABLE
        }

        override suspend fun report(payload: EgressReportPayload) {
            require(payload.slot == value.slot.key && payload.assignment == value.id)
            check(call(EgressHostCall.REPORT, payload.toWire().toString()).isEmpty())
        }

        private fun call(operation: EgressHostCall, json: String): kotlinx.serialization.json.JsonObject {
            val data = Parcel.obtain()
            val reply = Parcel.obtain()
            try {
                data.writeInterfaceToken(EgressHostCall.DESCRIPTOR)
                data.writeString(json)
                check(host.transact(operation.code, data, reply, 0))
                reply.readException()
                check(reply.readInt() == ModuleProtocol.ACCEPTED)
                val result = EgressLease.parseReply(checkNotNull(reply.readString()))
                check(reply.dataAvail() == 0)
                return result
            } finally {
                data.recycle()
                reply.recycle()
            }
        }
    }
}
