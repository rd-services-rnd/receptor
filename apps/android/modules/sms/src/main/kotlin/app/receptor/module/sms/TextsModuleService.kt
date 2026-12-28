package app.receptor.module.sms

import android.app.Service
import android.content.Intent
import android.os.IBinder
import receptor.core.modules.ModuleProtocol

class TextsModuleService : Service() {
    private var binder: TextsModuleBinder? = null

    override fun onBind(intent: Intent): IBinder? {
        if (intent.action != ModuleProtocol.DISCOVERY_ACTION) return null
        return TextsModuleBinder(this).also { binder = it }
    }

    override fun onUnbind(intent: Intent): Boolean {
        binder?.close()
        binder = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        binder?.close()
        binder = null
        super.onDestroy()
    }
}
