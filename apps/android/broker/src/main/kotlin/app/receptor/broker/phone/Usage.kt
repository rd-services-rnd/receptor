package app.receptor.broker.phone

import app.receptor.broker.BrokerApp
import app.receptor.broker.risk.requireAccess
import receptor.core.abilities.AbilityId
import receptor.core.apps.AppLabels.Fallback
import android.app.AppOpsManager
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
        call.emitList(AndroidUsageRecord(app).listEvents(since, System.currentTimeMillis()).filterNot { app.denyList.isDenied(it.packageName) }.map { event ->
            buildJsonObject {
                put("time", Instant.ofEpochMilli(event.atMs).toString())
                put("event", event.kind.text)
                event.packageName?.takeIf { event.kind.isAboutAnApp }?.let { put("package", it) }
            }
        })
        return Exit.OK
    }
}
