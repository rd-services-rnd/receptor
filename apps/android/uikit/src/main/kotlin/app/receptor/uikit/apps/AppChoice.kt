package app.receptor.uikit.apps

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager

data class AppChoice(val packageName: String, val label: String)

data class PickerLine(val choice: AppChoice, val hasSharedLabel: Boolean)

fun toPickerLines(apps: List<AppChoice>): List<PickerLine> {
    val sharedLabels = apps.groupingBy { it.label.lowercase() }.eachCount().filterValues { it > 1 }.keys
    return apps.map { PickerLine(it, it.label.lowercase() in sharedLabels) }
}

fun filterByName(lines: List<PickerLine>, search: String): List<PickerLine> =
    lines.filter { it.choice.label.contains(search.trim(), ignoreCase = true) }

fun listInstalledApps(context: Context, isOffered: (String) -> Boolean = { true }): List<AppChoice> {
    val packages = context.packageManager
    val launchers = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    return packages.queryIntentActivities(launchers, PackageManager.ResolveInfoFlags.of(0))
        .map { AppChoice(it.activityInfo.packageName, it.loadLabel(packages).toString()) }
        .filter { it.packageName != context.packageName && isOffered(it.packageName) }
        .distinctBy(AppChoice::packageName)
        .sortedBy { it.label.lowercase() }
}
