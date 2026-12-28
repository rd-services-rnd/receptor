package app.receptor.module.places

import android.app.Service
import android.content.Intent
import android.os.IBinder
import receptor.core.modules.ModuleProtocol

class PlacesModuleService : Service() {
    private var binder: PlacesModuleBinder? = null

    override fun onBind(intent: Intent): IBinder? {
        if (intent.action != ModuleProtocol.DISCOVERY_ACTION) return null
        return PlacesModuleBinder(this).also { binder = it }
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
