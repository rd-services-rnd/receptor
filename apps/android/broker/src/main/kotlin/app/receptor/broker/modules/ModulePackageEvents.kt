package app.receptor.broker.modules

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import app.receptor.broker.BrokerApp
import kotlinx.coroutines.launch
import receptor.core.modules.ModulePackageName

internal object ModulePackageEvents {
    private const val PACKAGE_SCHEME = "package"

    fun watch(app: BrokerApp) {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addDataScheme(PACKAGE_SCHEME)
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val removed = findRemovedPackage(intent)
                val isRelevant = removed != null || intent.action == Intent.ACTION_PACKAGE_ADDED || intent.action == Intent.ACTION_PACKAGE_REPLACED
                if (!isRelevant) return
                val pending = goAsync()
                app.scope.launch {
                    try {
                        if (removed != null) app.modules.onPackageRemoved(removed) else app.modules.rescan()
                    } finally {
                        pending.finish()
                    }
                }
            }
        }
        app.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
    }

    private fun findRemovedPackage(intent: Intent): String? {
        if (intent.action != Intent.ACTION_PACKAGE_REMOVED || intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) return null
        return intent.data?.schemeSpecificPart?.takeIf(ModulePackageName::isValid)
    }
}
