package app.receptor.broker.apps

import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import receptor.core.apps.SystemPackages
import android.content.Intent
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import receptor.core.apps.AppLabels
import receptor.core.apps.AppLabels.Fallback
import receptor.core.wire.Wire

fun buildAppLabels(context: Context): AppLabels<ApplicationInfo> = AppLabels(
    getInfo = { pkg -> context.packageManager.getApplicationInfo(pkg, 0) },
    readLabel = { info -> context.packageManager.getApplicationLabel(info).toString() },
    isMissingPackage = { it is PackageManager.NameNotFoundException },
    healthConnectPackages = SystemPackages.HEALTH_CONNECT,
    recordFailure = BrokerLog::recordFailure,
    recordMissingPackage = BrokerLog::recordEvent,
)

private fun listLauncherActivities(pm: PackageManager): List<ResolveInfo> =
    pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), PackageManager.ResolveInfoFlags.of(0))

fun listLauncherAppLabels(app: BrokerApp): List<Pair<String, String>> {
    val pm = app.packageManager
    return AppLabels.listLauncherLabels(listLauncherActivities(pm),
        packageName = { it.activityInfo.packageName },
        readLabel = { it.loadLabel(pm).toString() },
        isHidden = app.denyList::isDenied,
    )
}

internal fun <Entry> toPickableApps(
    entries: List<Entry>,
    packageName: (Entry) -> String,
    readLabel: (Entry) -> String,
): List<Pair<String, String>> = AppLabels.listLauncherLabels(entries, packageName, readLabel, isHidden = { it in Wire.RECEPTOR_PACKAGES })

fun listPickableApps(app: BrokerApp): List<Pair<String, String>> = toPickableApps(
    listLauncherActivities(app.packageManager),
    packageName = { it.activityInfo.packageName },
    readLabel = { app.labels.readOrUsePackageName(it.activityInfo.packageName, Fallback.MISSING_PACKAGE) },
)
