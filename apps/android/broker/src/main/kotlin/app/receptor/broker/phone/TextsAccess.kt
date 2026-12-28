package app.receptor.broker.phone

import android.Manifest
import android.content.pm.PackageManager
import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import app.receptor.broker.abilities.GrantFacts
import app.receptor.broker.risk.buildMissingAccessFailure
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import receptor.core.modules.ModuleInterface.Standard
import receptor.core.modules.texts.TextsCall
import receptor.core.modules.texts.TextsRequest
import app.receptor.broker.modules.ModuleClient
import app.receptor.broker.modules.ModuleEndpoint

internal class TextsAccess(
    private val scope: CoroutineScope,
    private val findEndpoint: () -> ModuleEndpoint?,
    private val isGranted: (permission: String, pkg: String) -> Boolean,
    private val getClient: () -> ModuleClient,
    private val watch: suspend () -> Deferred<Unit>,
) {
    constructor(app: BrokerApp) : this(
        app.scope,
        { app.modules.findEndpoint(Standard.TEXTS) },
        { permission, pkg -> app.packageManager.checkPermission(permission, pkg) == PackageManager.PERMISSION_GRANTED },
        { app.moduleClient },
        {
            TextsJournal.watch(app.moduleClient, app.recentCodes) { kind, content, untrusted ->
                app.events.record(kind, data = content, untrusted = untrusted)
            }
        },
    )

    private val watchLock = Mutex()
    private var current: Watch? = null

    private class Watch(val provider: ModuleEndpoint, val connectionEnded: Deferred<Unit>)

    fun requireSendAccess(owner: String) = requireModulePermission(Manifest.permission.SEND_SMS, "sending texts", owner)

    fun requireReadAccess(owner: String) = requireModulePermission(Manifest.permission.READ_SMS, "text messages", owner)

    private fun requireModulePermission(permission: String, what: String, owner: String) {
        val pkg = findPermissionPackage() ?: return
        if (!isGranted(permission, pkg)) throw buildMissingAccessFailure(what, owner)
    }

    fun findPermissionPackage(): String? = findEndpoint()?.pkg?.packageName

    fun listHeldPermissions(): Set<String> =
        findPermissionPackage()?.let(::listHeldPermissions).orEmpty()

    fun getGrantFacts(): GrantFacts.TextsFacts {
        val pkg = findPermissionPackage() ?: return GrantFacts.TextsFacts(emptySet())
        return GrantFacts.TextsFacts(listHeldPermissions(pkg))
    }

    private fun listHeldPermissions(pkg: String): Set<String> =
        PERMISSIONS.filterTo(mutableSetOf()) { isGranted(it, pkg) }

    fun refreshWatch(): Job =
        scope.launch {
            watchLock.withLock {
                val endpoint = findEndpoint()
                val canWatch = endpoint != null && Manifest.permission.RECEIVE_SMS in listHeldPermissions(endpoint.pkg.packageName)
                val isWatching = endpoint != null && current?.provider == endpoint && current?.connectionEnded?.isCompleted == false
                if (canWatch == isWatching) return@withLock
                val registered = BrokerLog.catchAndRecordFailureRethrowingCancellation("Texts module watch unavailable") {
                    if (canWatch) watch() else getClient().call(TextsCall.WATCH, TextsRequest.Empty).connectionEnded
                }.getOrNull()
                current = registered?.takeIf { canWatch && findEndpoint() == endpoint }?.let { Watch(checkNotNull(endpoint), it) }
            }
        }

    companion object {
        val READ_PERMISSIONS = listOf(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS)
        val SEND_PERMISSIONS = listOf(Manifest.permission.SEND_SMS)
        private val PERMISSIONS = READ_PERMISSIONS + SEND_PERMISSIONS
    }
}
