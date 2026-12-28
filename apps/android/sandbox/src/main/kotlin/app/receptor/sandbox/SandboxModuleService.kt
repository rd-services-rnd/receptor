package app.receptor.sandbox

import android.app.Service
import android.content.Intent
import android.os.IBinder
import app.receptor.module.BrokerCaller
import receptor.core.modules.ModuleProtocol

class SandboxModuleService : Service() {
    private lateinit var binder: SandboxStub

    override fun onCreate() {
        super.onCreate()
        val app = SandboxApp.of(this)
        val caller = BrokerCaller(this, SandboxLog::recordFailure)
        binder = SandboxStub(
            SandboxDispatch(
                caller::isAllowed,
                IBinder::isBinderAlive,
                SandboxCalls(app)::answer,
                "Sandbox call refused from an app that is not the base app",
                SandboxLog::recordFailure,
            ),
        )
    }

    override fun onBind(intent: Intent): IBinder? = if (intent.action == ModuleProtocol.DISCOVERY_ACTION) binder else null

    override fun onDestroy() {
        SandboxApp.of(this).egress.stop()
        super.onDestroy()
    }
}
