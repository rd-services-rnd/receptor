package app.receptor.broker.phone

import app.receptor.broker.BrokerApp
import app.receptor.broker.apps.AppGate
import app.receptor.broker.risk.requireAccess
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import receptor.core.abilities.AbilityId
import receptor.core.apps.AppLabels.Fallback
import receptor.core.apps.SystemPackages
import receptor.core.apps.UsageAppKind
import receptor.core.apps.UsageEvent
import receptor.core.apps.UsageEventKind
import receptor.core.apps.UsageRecord

internal class AndroidUsageRecord(private val app: BrokerApp) : UsageRecord {
    private val passedThrough by lazy { SystemPackages.SYSTEM_SURFACES + setOfNotNull(AppGate.findHomePackage(app)) }
    private val hidden by lazy { app.denyList.listHiddenPackages() }

    override fun requireAccess() = requireAccess(hasUsageAccess(app), "Usage access", AbilityId.USAGE)

    override fun listEvents(fromMs: Long, untilMs: Long): List<UsageEvent> {
        val events = app.getSystemService(UsageStatsManager::class.java).queryEvents(fromMs, untilMs)
        val event = UsageEvents.Event()
        return buildList {
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                kinds[event.eventType]?.let { add(UsageEvent(event.timeStamp, it, event.packageName)) }
            }
        }
    }

    override fun toAppKind(packageName: String): UsageAppKind = when (packageName) {
        in hidden -> UsageAppKind.HIDDEN
        in passedThrough -> UsageAppKind.HOME_SCREEN
        else -> UsageAppKind.APP
    }

    override fun toAppName(packageName: String): String = app.labels.readOrUsePackageName(packageName, Fallback.MISSING_PACKAGE)

    private companion object {
        val kinds = mapOf(
            UsageEvents.Event.ACTIVITY_RESUMED to UsageEventKind.APP_OPENED,
            UsageEvents.Event.ACTIVITY_PAUSED to UsageEventKind.APP_LEFT,
            UsageEvents.Event.SCREEN_INTERACTIVE to UsageEventKind.SCREEN_ON,
            UsageEvents.Event.SCREEN_NON_INTERACTIVE to UsageEventKind.SCREEN_OFF,
            UsageEvents.Event.KEYGUARD_SHOWN to UsageEventKind.LOCKED,
            UsageEvents.Event.KEYGUARD_HIDDEN to UsageEventKind.UNLOCKED,
            UsageEvents.Event.DEVICE_SHUTDOWN to UsageEventKind.SHUT_DOWN,
            UsageEvents.Event.DEVICE_STARTUP to UsageEventKind.STARTED_UP,
        )
    }
}
