package app.receptor.module.pin

import android.os.Binder
import android.os.Parcel
import android.os.IBinder
import receptor.core.modules.pin.PinSink
import receptor.core.screen.SavedPin
import app.receptor.module.BrokerCaller
import receptor.core.modules.ModuleInterface.Standard
import receptor.core.modules.ModuleProtocol
import receptor.core.modules.pin.PinCall
import receptor.core.modules.pin.PinPlacement
import receptor.core.modules.pin.PinRefusal
import receptor.core.modules.pin.PinReply
import receptor.core.modules.pin.PinRequest
import receptor.core.modules.pin.PinTarget

internal class PinModuleBinder(
    private val caller: BrokerCaller,
    private val store: PinStore,
    private val places: PinPlaces,
) : Binder() {
    private val turn = PinCallTurn()

    init { attachInterface(null, Standard.SCREEN_PIN.descriptor) }

    override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
        if (!caller.isAllowed(getCallingUid())) throw SecurityException("Caller is not the trusted Receptor app")
        val call = PinCall.entries.firstOrNull { it.code == code } ?: return super.onTransact(code, data, reply, flags)
        data.enforceInterface(Standard.SCREEN_PIN.descriptor)
        if (reply == null || !ModuleProtocol.isSynchronous(flags)) return false
        return turn.runUnlessBusy(call, onBusy = { refuse(reply, PinRefusal.BUSY) }) { dispatch(call, data, reply) }
    }

    private fun <Q : PinRequest, A : PinReply> dispatch(call: PinCall<Q, A>, data: Parcel, reply: Parcel): Boolean {
        var sink: IBinder? = null
        val packet = runPinModuleCall(call, read = {
            val json = checkNotNull(data.readString())
            if (call == PinCall.TYPE_PIN) sink = checkNotNull(data.readStrongBinder())
            require(data.dataAvail() == 0)
            json
        }, { perform(it, sink) }, PinLog::recordFailure)
        return write(reply, packet.status, packet.json)
    }

    private fun perform(args: PinRequest, sink: IBinder?): PinReply? = when (args) {
        is PinRequest.FindPlace -> findPlace(args)
        is PinRequest.Release -> places.consume(args.place, store::release)?.let {
            sendPin(checkNotNull(sink), it)
            PinReply.Empty
        }
        PinRequest.ListPins -> PinReply.Listed(store.list())
        is PinRequest.Forget -> {
            store.delete(args.target)
            places.delete(args.target)
            PinReply.Empty
        }
    }

    private fun sendPin(sink: IBinder, pin: SavedPin) {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            data.writeInterfaceToken(PinSink.DESCRIPTOR)
            data.writeString(PinSink.encode(pin))
            check(sink.transact(PinSink.TYPE, data, reply, 0))
            reply.readException()
            check(reply.readInt() == ModuleProtocol.ACCEPTED && reply.readString() == "{}" && reply.dataAvail() == 0)
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    private fun findPlace(args: PinRequest.FindPlace): PinReply.Place? {
        val target = PinTarget.fromPackage(args.packageName)
        val record = store.find(target) ?: return null
        val placement = PinPlacement.find(args) ?: return null
        return PinReply.Place(placement.field.toField(), placement.keys.map { it.id }, record.label, record.shouldAsk(target), places.issue(target, record))
    }

    private fun refuse(reply: Parcel, refusal: PinRefusal): Boolean = write(reply, ModuleProtocol.REFUSED, refusal.encode())

    private fun write(reply: Parcel, status: Int, json: String): Boolean {
        reply.writeNoException()
        reply.writeInt(status)
        reply.writeString(json)
        return true
    }
}
