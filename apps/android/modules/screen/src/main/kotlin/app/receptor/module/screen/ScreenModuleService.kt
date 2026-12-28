package app.receptor.module.screen

import app.receptor.module.BrokerCaller
import android.app.Service
import android.content.Intent
import android.os.IBinder
import receptor.core.modules.ModuleProtocol

class ScreenModuleService : Service() {
    private var binder: ScreenModuleBinder? = null

    override fun onBind(intent: Intent): IBinder? {
        if (intent.action != ModuleProtocol.DISCOVERY_ACTION) return null
        return ScreenModuleBinder(BrokerCaller(this, ScreenLog::recordFailure)) { ScreenProtection.readSetupStatus(this) }.also { binder = it }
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
