package app.receptor.module.sms

import android.os.IBinder
import app.receptor.module.RemoteModuleCallback
import receptor.core.modules.texts.TextsEvent

internal object SmsWatch {
    private class Registration(binder: IBinder) {
        val callback = RemoteModuleCallback(binder, TextsEvent.TEXT_RECEIVED, TextsLog::recordFailure) { clear(this) }
    }

    private var current: Registration? = null

    @Synchronized
    fun replace(binder: IBinder?) {
        clear(current)
        if (binder == null) return
        val registration = Registration(binder)
        registration.callback.linkToDeath()
        current = registration
    }

    @Synchronized
    fun onReceived(recordFailure: (String) -> Unit, parse: () -> TextsEvent.Received?) {
        val registration = current ?: return recordFailure("Received text dropped without a watch")
        val event = parse() ?: return
        if (!registration.callback.send(event)) clear(registration)
    }

    @Synchronized
    private fun clear(registration: Registration?) {
        if (current !== registration) return
        current = null
        registration?.callback?.close()
    }
}
