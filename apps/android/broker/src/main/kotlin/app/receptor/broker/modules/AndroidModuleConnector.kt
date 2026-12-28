package app.receptor.broker.modules

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import receptor.core.modules.ModuleInterface.Standard
import app.receptor.broker.BrokerLog
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import receptor.core.modules.ModuleProtocol

internal class AndroidModuleConnector(
    private val context: Context,
    private val packages: ModulePackages,
) : ModuleConnector {
    private val transactions = Dispatchers.IO.limitedParallelism(MAX_IN_FLIGHT)

    override suspend fun bind(endpoint: ModuleEndpoint): ModuleLink? {
        if (endpoint.standard == Standard.PLACES &&
            context.packageManager.checkSignatures(context.packageName, endpoint.pkg.packageName) != PackageManager.SIGNATURE_MATCH
        ) return null
        val component = ComponentName(endpoint.pkg.packageName, endpoint.service.className)
        val connection = Connection(component)
        val intent = Intent(ModuleProtocol.DISCOVERY_ACTION).setComponent(component)
        val bound = BrokerLog.catchAndRecordFailure("Module bind failed") {
            context.bindService(intent, Context.BIND_AUTO_CREATE, context.mainExecutor, connection)
        }.getOrNull() == true
        var link: AndroidModuleLink? = null
        try {
            if (!bound) return null
            val binder = connection.ready.await() ?: return null
            val appLink = AndroidModuleLink(binder, endpoint, connection.ended, transactions, ::isCallbackCaller) {
                unbind(connection)
            }
            if (!appLink.linkToDeath()) return null
            link = appLink
            return appLink
        } finally {
            if (link == null) unbind(connection)
        }
    }

    private fun isCallbackCaller(uid: Int, endpoint: ModuleEndpoint): Boolean =
        context.packageManager.getPackagesForUid(uid)?.singleOrNull() == endpoint.pkg.packageName && endpoint.isCurrent(packages)

    private fun unbind(connection: Connection) {
        BrokerLog.runOrLetRecorderHandleFailure("Module unbind failed") { context.unbindService(connection) }
    }

    private class Connection(private val expected: ComponentName) : ServiceConnection {
        val ready = CompletableDeferred<IBinder?>()
        val ended = CompletableDeferred<Unit>()

        override fun onServiceConnected(name: ComponentName, service: IBinder) {
            if (name != expected) close() else ready.complete(service)
        }

        override fun onServiceDisconnected(name: ComponentName) = close()
        override fun onBindingDied(name: ComponentName) = close()
        override fun onNullBinding(name: ComponentName) = close()

        private fun close() {
            ended.complete(Unit)
            ready.complete(null)
        }
    }

    companion object {
        private const val MAX_IN_FLIGHT = 4
    }
}
