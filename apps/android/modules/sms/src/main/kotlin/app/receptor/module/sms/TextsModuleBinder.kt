package app.receptor.module.sms

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Binder
import android.os.IBinder
import android.os.OperationCanceledException
import android.os.Parcel
import android.os.RemoteException
import android.os.SystemClock
import android.telephony.SmsManager
import app.receptor.module.BrokerCaller
import receptor.core.catchAndRecordFailure
import receptor.core.modules.ModuleInterface.Standard
import receptor.core.modules.ModuleProtocol
import receptor.core.modules.texts.TextsCall
import receptor.core.modules.texts.TextsRefusal
import receptor.core.modules.texts.TextsReply
import receptor.core.modules.texts.TextsRequest
import java.util.concurrent.atomic.AtomicBoolean

internal class TextsModuleBinder(private val context: Context) : Binder(), AutoCloseable {
    private val caller = BrokerCaller(context, TextsLog::recordFailure)
    private val query = SmsQuery(context)
    private val send = SmsSend(context)
    private val busy = AtomicBoolean()
    private val lifecycle = Any()
    @Volatile private var closed = false

    init {
        attachInterface(null, Standard.TEXTS.descriptor)
    }

    override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
        val startedAtMs = SystemClock.uptimeMillis()
        if (!caller.isAllowed(getCallingUid())) throw SecurityException("Caller is not the trusted Receptor app")
        val call = TextsCall.entries.firstOrNull { it.code == code } ?: return super.onTransact(code, data, reply, flags)
        data.enforceInterface(Standard.TEXTS.descriptor)
        if (reply == null || !ModuleProtocol.isSynchronous(flags)) return false
        if (!busy.compareAndSet(false, true)) return refuse(reply, TextsRefusal.BUSY)
        try {
            return dispatch(call, data, reply, startedAtMs + call.deadlineMs)
        } finally {
            busy.set(false)
        }
    }

    private fun <Q : TextsRequest, A : TextsReply> dispatch(call: TextsCall<Q, A>, data: Parcel, reply: Parcel, deadlineMs: Long): Boolean {
        val (args, callback) = TextsLog::recordFailure.catchAndRecordFailure("Invalid Texts module arguments") {
            val args = call.parseRequest(checkNotNull(data.readString()))
            val callback = if (call.callback == null) null else data.readStrongBinder()
            require(data.dataAvail() == 0)
            args to callback
        }.getOrNull() ?: return refuse(reply, TextsRefusal.INVALID)

        val identity = clearCallingIdentity()
        val result = try {
            TextsLog::recordFailure.catchAndRecordFailure("Texts module call failed") {
                requireActive(deadlineMs)
                @Suppress("UNCHECKED_CAST")
                call.encodeReply(perform(args, callback, deadlineMs) as A)
            }
        } finally {
            restoreCallingIdentity(identity)
        }
        val json = result.getOrElse {
            return refuse(reply, when (it) {
                is TextsCallFailure -> it.refusal
                is RemoteException, is SecurityException -> TextsRefusal.UNAVAILABLE
                is OperationCanceledException -> TextsRefusal.TIMEOUT
                is IllegalArgumentException -> if (args is TextsRequest.Query) TextsRefusal.INVALID else TextsRefusal.FAILED
                else -> TextsRefusal.FAILED
            })
        }
        return write(reply, ModuleProtocol.ACCEPTED, json)
    }

    private fun perform(args: TextsRequest, callback: IBinder?, deadlineMs: Long): TextsReply = when (args) {
        is TextsRequest.Send -> {
            requirePermission(Manifest.permission.SEND_SMS)
            val manager = checkNotNull(context.getSystemService(SmsManager::class.java))
            val subscription = findDefaultTextsSubscription() ?: throw TextsCallFailure(TextsRefusal.FAILED)
            val sms = manager.createForSubscriptionId(subscription)
            val parts = sms.divideMessage(args.body)
            requireActive(deadlineMs)
            send.sendAndAwaitSentResults(sms, args.to, parts, deadlineMs)
            TextsReply.Empty
        }
        is TextsRequest.Query -> {
            requirePermission(Manifest.permission.READ_SMS)
            query.read(args, deadlineMs)
        }
        TextsRequest.Empty -> synchronized(lifecycle) {
            requireActive(deadlineMs)
            if (callback != null) requirePermission(Manifest.permission.RECEIVE_SMS)
            SmsWatch.replace(callback)
            TextsReply.Empty
        }
    }

    private fun requireActive(deadlineMs: Long) {
        if (closed) throw TextsCallFailure(TextsRefusal.UNAVAILABLE)
        if (SystemClock.uptimeMillis() >= deadlineMs) throw TextsCallFailure(TextsRefusal.TIMEOUT)
    }

    private fun requirePermission(permission: String) {
        if (context.checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) throw TextsCallFailure(TextsRefusal.UNAVAILABLE)
    }

    private fun refuse(reply: Parcel, reason: TextsRefusal): Boolean = write(reply, ModuleProtocol.REFUSED, reason.encode())

    private fun write(reply: Parcel, status: Int, json: String): Boolean {
        reply.writeNoException()
        reply.writeInt(status)
        reply.writeString(json)
        return true
    }

    override fun close() {
        synchronized(lifecycle) {
            if (closed) return
            closed = true
            SmsWatch.replace(null)
        }
    }
}
