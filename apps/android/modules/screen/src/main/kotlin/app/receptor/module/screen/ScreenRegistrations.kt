package app.receptor.module.screen

import app.receptor.module.RemoteModuleCallback
import android.os.IBinder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import receptor.core.modules.ModuleProtocol
import receptor.core.modules.screen.ScreenEvent
import receptor.core.modules.screen.ScreenReply

internal class ScreenRegistrations(
    private val scope: CoroutineScope,
    private val indicator: ActingIndicator,
    private val snapshots: ScreenSnapshots,
) {
    private var watch: RemoteModuleCallback<ScreenReply.FrontApp>? = null
    private var acting: RemoteModuleCallback<ScreenReply.Empty>? = null
    private var sendFrontJob: Job? = null
    private var currentFront = ScreenReply.FrontApp(null)
    private var currentWindowId: Int? = null

    fun start() {
        ScreenService.onFrontChanged = ::onFrontChanged
    }

    fun watch(service: ScreenService, binder: IBinder?) = watch(binder) { service.readFrontPackage() }

    fun watch(binder: IBinder?, readFrontPackage: () -> String?) {
        clearWatch()
        if (binder == null) return
        val registration = RemoteModuleCallback(binder, ScreenEvent.FRONT_CHANGED, ScreenLog::recordFailure) {
            scope.launch { if (watchBinder === binder) clearWatch() }
        }
        registration.linkToDeath()
        watch = registration
        watchBinder = binder
        try {
            onFrontChanged(readFrontPackage())
        } catch (failure: Throwable) {
            clearWatch()
            throw failure
        }
    }

    private var watchBinder: IBinder? = null

    fun showActing(service: ScreenService, binder: IBinder?, agentName: String?) =
        showActing(binder) { stop -> indicator.show(service, agentName, stop) }

    fun showActing(binder: IBinder?, show: (() -> Unit) -> Unit) {
        clearActing()
        if (binder == null) return
        val registration = RemoteModuleCallback(binder, ScreenEvent.ACTING_STOPPED, ScreenLog::recordFailure) {
            scope.launch { if (actingBinder === binder) clearActing() }
        }
        registration.linkToDeath()
        actingBinder = binder
        acting = registration
        try {
            show {
                registration.send(ScreenReply.Empty)
                clearActing()
            }
        } catch (failure: Throwable) {
            clearActing()
            throw failure
        }
    }

    private var actingBinder: IBinder? = null

    private fun onFrontChanged(pkg: String?) {
        val windowId = ScreenService.instance?.rootInActiveWindow?.windowId
        if (currentFront.packageName != pkg || currentWindowId != windowId) snapshots.clear()
        currentWindowId = windowId
        currentFront = ScreenReply.FrontApp(pkg)
        val registration = watch ?: return
        if (sendFrontJob?.isActive == true) return
        sendFrontJob = scope.launch {
            delay(EVENT_INTERVAL_MS)
            if (!registration.send(currentFront)) clearWatch()
        }
    }

    fun close() {
        ScreenService.onFrontChanged = null
        clearWatch()
        clearActing()
        snapshots.clear()
    }

    private fun clearWatch() {
        sendFrontJob?.cancel()
        sendFrontJob = null
        watch?.close()
        watch = null
        watchBinder = null
    }

    private fun clearActing() {
        indicator.hide()
        acting?.close()
        acting = null
        actingBinder = null
    }

    companion object {
        private const val EVENT_INTERVAL_MS = 1_000L / ModuleProtocol.EVENT_MAX_PER_SECOND
    }
}
