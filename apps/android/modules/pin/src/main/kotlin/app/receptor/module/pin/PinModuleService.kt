package app.receptor.module.pin

import android.app.Service
import android.content.Intent
import android.os.IBinder
import android.os.SystemClock
import app.receptor.module.BrokerCaller
import receptor.core.Ids
import receptor.core.modules.ModuleProtocol
import java.security.SecureRandom

class PinModuleService : Service() {
    private val places = PinPlaces({ SystemClock.elapsedRealtime() }, SecureRandom().let { Ids(it::nextBytes, it::nextInt) })

    override fun onBind(intent: Intent): IBinder? {
        if (intent.action != ModuleProtocol.DISCOVERY_ACTION) return null
        return PinModuleBinder(BrokerCaller(this, PinLog::recordFailure), PinStore(this), places)
    }

    override fun onUnbind(intent: Intent): Boolean {
        places.clear()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        places.clear()
        super.onDestroy()
    }
}
