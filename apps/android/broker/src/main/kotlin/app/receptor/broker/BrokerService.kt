package app.receptor.broker

import app.receptor.broker.agents.OwnerPermissions
import app.receptor.broker.events.SystemEvents
import app.receptor.broker.notify.BrokerNotifications
import receptor.core.audit.AuditAction
import receptor.core.audit.AuditActor
import android.Manifest
import android.content.pm.PackageManager
import android.location.LocationManager
import receptor.core.abilities.AbilityId
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import receptor.core.android.BrokerServiceInput
import receptor.core.policy.AgentMode
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

private const val STATUS_DEBOUNCE_MS = 500L
private const val UTC_DAY_MS = 86_400_000L
private const val REFRESH_INTERVAL_MS = 60_000L

class BrokerService : Service() {
    private var locationActive = false
    private lateinit var systemEvents: SystemEvents
    private var jobs = mutableListOf<Job>()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val app = BrokerApp.of(this)
        startForeground(BrokerNotifications.STATUS_ID, BrokerNotifications.status(this), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        systemEvents = SystemEvents(app).also { it.start() }
        app.triggers.fireDue()
        if (!app.access.isPaused() && app.prefs.setupDone) app.shell.start()
        jobs += app.scope.launch {
            app.changes.collectLatest {
                app.places.refresh()
                refreshLocationType(app)
                delay(STATUS_DEBOUNCE_MS)
                app.problems.refreshIfTold()
                refresh()
            }
        }
        jobs += app.scope.launch {
            while (true) {
                app.problems.refreshOrRecordFailure()
                refresh()
                app.connectionHost.holdPortsWhilePaused()
                if (app.access.isPaused()) app.sandboxes.requestPendingStops()
                if (System.currentTimeMillis() % UTC_DAY_MS < REFRESH_INTERVAL_MS) {
                    app.events.prune()
                    app.auditCheck.verifyAndStore()
                }
                app.texts.refreshWatch()
                app.places.refresh()
                app.accessCheckIns.showDue()
                delay(REFRESH_INTERVAL_MS)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = BrokerApp.of(this)
        when (val input = BrokerServiceInput.parse(intent?.action) { intent?.getStringExtra(BrokerServiceInput.EXTRA_ID) }) {
            BrokerServiceInput.Start -> {
                if (!app.access.isPaused() && app.prefs.setupDone && !app.connectionHost.isStarted) {
                    app.shell.start()
                }
            }
            BrokerServiceInput.Pause -> app.pause("the notification")
            is BrokerServiceInput.DeleteTrigger -> {
                val id = input.id
                app.triggers.all().firstOrNull { it.id == id }?.let { t ->
                    app.triggers.removeById(t.id)
                    app.audit.record(AuditActor.OWNER, AuditAction.TRIGGER_REMOVE, t.name)
                    app.changed()
                }
                BrokerNotifications.clearTrigger(this, id)
            }
            is BrokerServiceInput.KeepAccess -> app.accessCheckIns.keep(input.connectionId)
            is BrokerServiceInput.StepDown -> {
                OwnerPermissions.narrowAgent(app, input.connectionId, AgentMode.BRAKE) { _, narrow -> narrow() }
                BrokerNotifications.clearAccessCheckIn(this, input.connectionId)
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        jobs.forEach { it.cancel() }
        BrokerApp.of(this).connectionHost.stop()
        systemEvents.stop()
        super.onDestroy()
    }

    private fun refresh() {
        BrokerNotifications.refreshStatus(this)
        KillSwitchTile.refresh(this)
    }

    private fun refreshLocationType(app: BrokerApp) {
        val enabled = app.prefs.isAbilityOn(AbilityId.LOCATION) &&
            checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED &&
            getSystemService(LocationManager::class.java).isLocationEnabled
        if (enabled == locationActive || (enabled && !app.isForeground)) return
        val types = ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or
            (if (enabled) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0)
        try {
            startForeground(BrokerNotifications.STATUS_ID, BrokerNotifications.status(this), types)
            locationActive = enabled
        } catch (e: SecurityException) {
            BrokerLog.recordFailure("Location foreground access unavailable")
        }
    }

    companion object {
        const val ACTION_PAUSE = BrokerServiceInput.ACTION_PAUSE
        const val ACTION_DELETE_TRIGGER = BrokerServiceInput.ACTION_DELETE_TRIGGER

        const val ACTION_KEEP_ACCESS = BrokerServiceInput.ACTION_KEEP_ACCESS
        const val ACTION_STEP_DOWN = BrokerServiceInput.ACTION_STEP_DOWN

        fun start(context: Context) {
            BrokerLog.runOrLetRecorderHandleFailure("Broker service start failed") {
                context.startForegroundService(Intent(context, BrokerService::class.java))
            }
        }
    }
}
