package app.receptor.broker.phone

import app.receptor.broker.BrokerApp
import app.receptor.broker.risk.requireAccess
import receptor.core.abilities.AbilityId
import receptor.core.apps.AppLabels.Fallback
import android.app.AppOpsManager
import android.app.usage.UsageEvents as AndroidUsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Process
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.Exit
import receptor.core.cli.ArgumentParser
import receptor.core.cli.Call
import receptor.core.cli.Command
import receptor.core.cli.Tier
import receptor.core.cli.SinceInput
import java.time.Instant

fun hasUsageAccess(context: Context): Boolean =
    context.getSystemService(AppOpsManager::class.java)
        .unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName) == AppOpsManager.MODE_ALLOWED

class UsageStats(private val app: BrokerApp) : Command() {
    override val arguments = ArgumentParser(SinceInput::parse)
    override val name = "usage stats"
    override val summary = "Screen time per app (default: since midnight)"
    override val tier = Tier.READ
    override val listing = true

    override suspend fun run(call: Call): Int {
        requireAccess(hasUsageAccess(app), "Usage access", AbilityId.USAGE)
        val since = call.arguments(arguments).getOrThrow().toEpochMillis(
            { java.time.LocalDate.now().atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli() },
            System::currentTimeMillis, java.time.ZoneId::systemDefault)
        val usm = app.getSystemService(UsageStatsManager::class.java)
        val stats = usm.queryAndAggregateUsageStats(since, System.currentTimeMillis()).values
            .filter { it.totalTimeInForeground > 0 && !app.denyList.isDenied(it.packageName) }
            .sortedByDescending { it.totalTimeInForeground }
        call.emitList(stats.map { s ->
            buildJsonObject {
                put("app", app.labels.readOrUsePackageName(s.packageName, Fallback.MISSING_PACKAGE))
                put("package", s.packageName)
                put("minutes", s.totalTimeInForeground / 60_000)
                put("last_used", Instant.ofEpochMilli(s.lastTimeUsed).toString())
            }
        })
        return Exit.OK
    }
}

class UsageEvents(private val app: BrokerApp) : Command() {
    override val arguments = ArgumentParser(SinceInput::parse)
    override val name = "usage events"
    override val summary = "App switches, screen on/off and unlocks (default: last hour)"
    override val tier = Tier.READ
    override val listing = true

    override suspend fun run(call: Call): Int {
        requireAccess(hasUsageAccess(app), "Usage access", AbilityId.USAGE)
        val since = call.arguments(arguments).getOrThrow().toEpochMillis(
            { System.currentTimeMillis() - 3_600_000 }, System::currentTimeMillis, java.time.ZoneId::systemDefault)
        val events = app.getSystemService(UsageStatsManager::class.java).queryEvents(since, System.currentTimeMillis())
        val rows = mutableListOf<kotlinx.serialization.json.JsonObject>()
        val e = AndroidUsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            val kind = KINDS[e.eventType] ?: continue
            if (app.denyList.isDenied(e.packageName)) continue
            rows += buildJsonObject {
                put("time", Instant.ofEpochMilli(e.timeStamp).toString())
                put("event", kind)
                e.packageName?.takeIf { kind.startsWith("app") }?.let { put("package", it) }
            }
        }
        call.emitList(rows)
        return Exit.OK
    }

    companion object {
        private val KINDS = mapOf(
            AndroidUsageEvents.Event.ACTIVITY_RESUMED to "app opened",
            AndroidUsageEvents.Event.ACTIVITY_PAUSED to "app left",
            AndroidUsageEvents.Event.SCREEN_INTERACTIVE to "screen on",
            AndroidUsageEvents.Event.SCREEN_NON_INTERACTIVE to "screen off",
            AndroidUsageEvents.Event.KEYGUARD_SHOWN to "locked",
            AndroidUsageEvents.Event.KEYGUARD_HIDDEN to "unlocked",
            AndroidUsageEvents.Event.DEVICE_SHUTDOWN to "shut down",
            AndroidUsageEvents.Event.DEVICE_STARTUP to "started up",
        )
    }
}
