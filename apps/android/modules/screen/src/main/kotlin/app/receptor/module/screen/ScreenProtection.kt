package app.receptor.module.screen

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.view.accessibility.AccessibilityNodeInfo
import app.receptor.module.screen.avoid.SavedAvoidList
import receptor.core.catchAndRecordFailure
import receptor.core.modules.screen.ScreenReply.SetupStatus
import receptor.core.modules.screen.ScreenReply.SetupStatus.AvoidList

internal object ScreenProtection {
    private const val FILE = "screen_guard"
    private const val AVOIDED = "avoided_packages"
    private const val CHANNEL = "screen_paused"
    private const val NOTICE = 1

    fun read(context: Context): Set<String>? = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getStringSet(AVOIDED, null)

    fun save(context: Context, chosen: Set<String>): Boolean {
        val preferences = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        return saveOrRestore(findReadable(context), chosen.toSet()) { list -> preferences.edit().putStringSet(AVOIDED, list).commit() }
    }

    fun readSetupStatus(context: Context): SetupStatus {
        return toSetupStatus(readOrRecordFailure(context))
    }

    fun readAvoidList(context: Context): SavedAvoidList = SavedAvoidList.from(readOrRecordFailure(context))

    fun findReadable(context: Context): Set<String>? = readOrRecordFailure(context).getOrNull()

    private fun readOrRecordFailure(context: Context): Result<Set<String>?> =
        ScreenLog::recordFailure.catchAndRecordFailure("Could not read the list of apps to avoid") { read(context)?.toSet() }

    fun canNotifyOwner(context: Context): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java)
        return manager.areNotificationsEnabled() && manager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    fun notifyOwner(context: Context) {
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        ScreenLog::recordFailure.catchAndRecordFailure("Could not show the pause notice") {
            val manager = context.getSystemService(NotificationManager::class.java)
            val title = context.getString(R.string.screen_paused)
            manager.createNotificationChannel(NotificationChannel(CHANNEL, title, NotificationManager.IMPORTANCE_LOW))
            manager.notify(NOTICE, Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.module_glyph)
                .setContentTitle(title)
                .setOnlyAlertOnce(true)
                .setLocalOnly(true)
                .build())
        }
    }
}

internal fun toSetupStatus(list: Result<Set<String>?>): SetupStatus = SetupStatus(
    SetupStatus.VERSION,
    list.fold({ if (it == null) AvoidList.NOT_SAVED else AvoidList.SAVED }) { AvoidList.UNREADABLE },
)

internal fun saveOrRestore(previous: Set<String>?, chosen: Set<String>, write: (Set<String>?) -> Boolean): Boolean {
    val isSaved = write(chosen)
    if (!isSaved) write(previous)
    return isSaved
}

internal fun AccessibilityNodeInfo.isSensitiveField() = isPassword || isAccessibilityDataSensitive
