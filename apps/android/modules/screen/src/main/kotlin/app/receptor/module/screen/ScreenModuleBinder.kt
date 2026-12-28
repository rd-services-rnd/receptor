package app.receptor.module.screen

import app.receptor.module.BrokerCaller
import android.app.PendingIntent
import android.os.Binder
import android.os.Parcel
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import receptor.core.catchAndRecordFailure
import receptor.core.modules.ModuleInterface.Standard
import receptor.core.modules.ModuleProtocol
import receptor.core.modules.screen.ScreenCall
import receptor.core.modules.screen.ScreenRefusal
import receptor.core.modules.screen.ScreenReply
import receptor.core.modules.screen.ScreenRequest
import java.util.concurrent.atomic.AtomicBoolean

internal class ScreenModuleBinder(
    private val caller: BrokerCaller,
    private val readSetupStatus: () -> ScreenReply.SetupStatus,
) : Binder(), AutoCloseable {
    private val scope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())
    private val snapshots = ScreenSnapshots()
    private val indicator = ActingIndicator()
    private val registrations = ScreenRegistrations(scope, indicator, snapshots)
    private val busy = AtomicBoolean()
    private val closed = AtomicBoolean()

    init {
        attachInterface(null, Standard.SCREEN.descriptor)
        registrations.start()
    }

    override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
        if (!caller.isAllowed(getCallingUid())) throw SecurityException("Caller is not the trusted Receptor app")
        val op = ScreenCall.entries.firstOrNull { it.code == code } ?: return super.onTransact(code, data, reply, flags)
        data.enforceInterface(Standard.SCREEN.descriptor)
        if (reply == null || !ModuleProtocol.isSynchronous(flags)) return false
        if (op == ScreenCall.SETUP_STATUS) return replySetupStatus(data, reply)
        val startedAtMs = SystemClock.elapsedRealtime()
        if (!busy.compareAndSet(false, true)) return refuse(reply, ScreenRefusal.BUSY)
        try {
            return dispatch(op, data, reply, startedAtMs)
        } finally {
            busy.set(false)
        }
    }

    private fun replySetupStatus(data: Parcel, reply: Parcel): Boolean {
        val isValid = ScreenLog::recordFailure.catchAndRecordFailure("Invalid Screen module arguments") {
            ScreenCall.SETUP_STATUS.parseRequest(checkNotNull(data.readString()))
            require(data.dataAvail() == 0)
        }.isSuccess
        if (!isValid) return refuse(reply, ScreenRefusal.INVALID)
        reply.writeNoException()
        reply.writeInt(ModuleProtocol.ACCEPTED)
        reply.writeString(ScreenCall.SETUP_STATUS.encodeReply(readSetupStatus()))
        return true
    }

    private fun <Q : ScreenRequest, A : ScreenReply> dispatch(
        op: ScreenCall<Q, A>, data: Parcel, reply: Parcel, startedAtMs: Long,
    ): Boolean {
        val request = ScreenLog::recordFailure.catchAndRecordFailure("Invalid Screen module arguments") {
            val args = op.parseRequest(checkNotNull(data.readString()))
            val callback = if (op.callback == null) null else data.readStrongBinder()
            val activity = if (op.takesPendingIntent) checkNotNull(data.readTypedObject(PendingIntent.CREATOR)) else null
            require(data.dataAvail() == 0)
            require(args !is ScreenRequest.ShowActing || args.active == (callback != null))
            Triple(args, callback, activity)
        }.getOrNull() ?: return refuse(reply, ScreenRefusal.INVALID)
        val (args, callback, activity) = request
        val deadlineMs = startedAtMs + op.timeoutMs(args)
        var sink: PinCapability? = null
        val outcome = ScreenLog::recordFailure.catchAndRecordFailure("Screen module call failed") {
            runBlocking(scope.coroutineContext) {
                withTimeoutOrNull(deadlineMs - SystemClock.elapsedRealtime()) {
                    if (closed.get()) throw ModuleCallFailure(ScreenRefusal.UNAVAILABLE)
                    val service = ScreenService.instance ?: throw ModuleCallFailure(ScreenRefusal.UNAVAILABLE)
                    val cleanup = args is ScreenRequest.ShowActing && !args.active || op == ScreenCall.WATCH && callback == null
                    val pinLookup = args is ScreenRequest.Snapshot && args.keyboard
                    val identityOnly = op == ScreenCall.FRONT_APP || pinLookup || args is ScreenRequest.PreparePin
                    val front = if (cleanup) null else frontForCall(op) { service.readFrontPackage(identityOnly) }
                    val answer = if (args is ScreenRequest.PreparePin) {
                        sink = PinCapability(caller, scope, busy, deadlineMs, snapshots.takePinTarget(args))
                        ScreenReply.Empty to null
                    } else if (op == ScreenCall.FRONT_APP) {
                        ScreenReply.FrontApp(front) to null
                    } else perform(op, service, args, callback, activity)
                    if (!cleanup && op != ScreenCall.FRONT_APP && op != ScreenCall.WATCH) service.guard.onAllowedRequest()
                    @Suppress("UNCHECKED_CAST")
                    val encoded = op.encodeReply(answer.first as A)
                    encoded to answer.second
                } ?: throw ModuleCallFailure(ScreenRefusal.TIMEOUT)
            }
        }
        val (json, png) = outcome.getOrElse {
            return refuse(reply, (it as? ModuleCallFailure)?.reason ?: ScreenRefusal.FAILED)
        }
        val descriptor = if (png == null) null else {
            ScreenLog::recordFailure.catchAndRecordFailure("Screen module PNG pipe failed") {
                PngPipe.open(scope, png, deadlineMs)
            }.getOrNull() ?: return refuse(reply, ScreenRefusal.FAILED)
        }
        descriptor.use {
            reply.writeNoException()
            reply.writeInt(ModuleProtocol.ACCEPTED)
            reply.writeString(json)
            sink?.let(reply::writeStrongBinder)
            if (it != null) reply.writeFileDescriptor(it.fileDescriptor)
        }
        return true
    }

    private suspend fun perform(
        op: ScreenCall<*, *>, service: ScreenService, args: ScreenRequest, callback: android.os.IBinder?, activity: PendingIntent?,
    ): Pair<ScreenReply, ByteArray?> {
        val acts = ScreenActs(service, snapshots, indicator)
        val result = when (args) {
            is ScreenRequest.Snapshot -> {
                service.awaitIdleThenClearCache()
                if (args.keyboard) {
                    val window = service.requirePinRoot(args.packageName).windowId
                    requirePinWindow(service, args.packageName, window)
                    service.requirePinRoot(args.packageName, window)
                }
                snapshots.read(service, args)
            }
            is ScreenRequest.TargetApp -> {
                if (op == ScreenCall.OPEN_ACTIVITY) {
                    service.guard.requireAllowed(args.packageName, null, sensitive = false)
                    service.sendApprovedActivity(checkNotNull(activity))
                    return ScreenReply.Empty to null
                }
                service.awaitIdleThenClearCache()
                val captured = ScreenCapture.capture(service, args.packageName)
                return captured.reply to captured.png
            }
            is ScreenRequest.Find -> {
                service.awaitIdleThenClearCache()
                val matches = snapshots.findMatches(service, args.packageName, args.selector::matches)
                if (args.selector.nth == null && matches.size > 1) throw ModuleCallFailure(ScreenRefusal.AMBIGUOUS)
                matches.getOrNull((args.selector.nth ?: 1) - 1) ?: throw ModuleCallFailure(ScreenRefusal.NOT_FOUND)
            }
            is ScreenRequest.WaitFor -> waitFor(service, args)
            else -> {
                when (args) {
                    is ScreenRequest.PreparePin -> throw ModuleCallFailure(ScreenRefusal.INVALID)
                    is ScreenRequest.Press -> acts.press(args)
                    is ScreenRequest.Gesture -> acts.gesture(args)
                    is ScreenRequest.Type -> acts.type(args)
                    is ScreenRequest.Key -> acts.key(args)
                    is ScreenRequest.ShowActing -> {
                        if (args.active) service.requireFront(checkNotNull(args.packageName))
                        registrations.showActing(service, callback, args.agentName)
                    }
                    ScreenRequest.Empty -> {
                        when (op) {
                            ScreenCall.WATCH -> registrations.watch(service, callback)
                            ScreenCall.OPEN_CAPTURE -> service.sendApprovedActivity(checkNotNull(activity))
                            else -> throw ModuleCallFailure(ScreenRefusal.INVALID)
                        }
                    }
                }
                ScreenReply.Empty
            }
        }
        return result to null
    }

    private suspend fun waitFor(service: ScreenService, args: ScreenRequest.WaitFor): ScreenReply.WaitFor {
        val windowId = service.requireFront(args.packageName).windowId
        return withTimeoutOrNull(args.timeoutMs.toLong()) {
            while (true) {
                service.requireFront(args.packageName, windowId)
                val match = snapshots.findMatches(service, args.packageName, args.selector::matches)
                    .getOrNull((args.selector.nth ?: 1) - 1)
                if ((match == null) == args.gone) return@withTimeoutOrNull ScreenReply.WaitFor(match)
                delay(WAIT_POLL_MS)
                service.clearCache()
            }
            error("Unreachable")
        } ?: throw ModuleCallFailure(ScreenRefusal.TIMEOUT)
    }

    private fun refuse(reply: Parcel, reason: ScreenRefusal): Boolean {
        reply.writeNoException()
        reply.writeInt(ModuleProtocol.REFUSED)
        reply.writeString(reason.encode())
        return true
    }

    override fun close() {
        closed.set(true)
        registrations.close()
        scope.cancel()
    }

    companion object {
        private const val WAIT_POLL_MS = 250L
    }
}

internal fun frontForCall(op: ScreenCall<*, *>, read: () -> String?): String? {
    val front = read()
    if (front == null && op != ScreenCall.FRONT_APP) throw ModuleCallFailure(ScreenRefusal.UNAVAILABLE)
    return front
}
