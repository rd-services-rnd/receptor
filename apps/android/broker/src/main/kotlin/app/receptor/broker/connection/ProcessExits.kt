package app.receptor.broker.connection

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import app.receptor.broker.R

enum class ProcessExit(val agentText: String?, val ownerText: Int) {
    LOW_MEMORY("low memory", R.string.settings_stop_low_memory),
    CRASH("crash", R.string.settings_stop_crash),
    NOT_RESPONDING("not responding", R.string.settings_stop_anr),
    USER_REQUESTED("stopped by user", R.string.settings_stop_user),
    USER_STOPPED("force-stopped", R.string.settings_stop_user),
    PACKAGE_CHANGED(null, R.string.settings_stop_update),
    PERMISSION_CHANGE("permission changed", R.string.settings_stop_permission),
    EXCESSIVE_RESOURCE_USAGE("excessive resource use", R.string.settings_stop_battery),
    FROZEN("frozen", R.string.settings_stop_freezer),
    DEPENDENCY_DIED("dependency died", R.string.settings_stop_dependency),
    SIGNALED(null, R.string.settings_stop_other),
    EXIT_SELF("exited", R.string.settings_stop_self),
    OTHER("other", R.string.settings_stop_other),
    ;

    companion object {
        fun find(reason: Int): ProcessExit? = when (reason) {
            ApplicationExitInfo.REASON_LOW_MEMORY -> LOW_MEMORY
            ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE -> CRASH
            ApplicationExitInfo.REASON_ANR -> NOT_RESPONDING
            ApplicationExitInfo.REASON_USER_REQUESTED -> USER_REQUESTED
            ApplicationExitInfo.REASON_USER_STOPPED -> USER_STOPPED
            ApplicationExitInfo.REASON_PACKAGE_UPDATED, ApplicationExitInfo.REASON_PACKAGE_STATE_CHANGE -> PACKAGE_CHANGED
            ApplicationExitInfo.REASON_PERMISSION_CHANGE -> PERMISSION_CHANGE
            ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> EXCESSIVE_RESOURCE_USAGE
            ApplicationExitInfo.REASON_FREEZER -> FROZEN
            ApplicationExitInfo.REASON_DEPENDENCY_DIED -> DEPENDENCY_DIED
            ApplicationExitInfo.REASON_SIGNALED -> SIGNALED
            ApplicationExitInfo.REASON_EXIT_SELF -> EXIT_SELF
            ApplicationExitInfo.REASON_OTHER -> OTHER
            else -> null
        }
    }
}

object ProcessExits {
    data class Last(val reason: Int, val status: Int, val atMs: Long, val description: String?) {
        val exit: ProcessExit? get() = ProcessExit.find(reason)
    }

    fun findLast(context: Context): Last? =
        context.getSystemService(ActivityManager::class.java)
            .getHistoricalProcessExitReasons(context.packageName, 0, 1).firstOrNull()
            ?.let { Last(it.reason, it.status, it.timestamp, it.description) }

    fun toAgentText(last: Last): String = when {
        last.exit == ProcessExit.SIGNALED -> "signal ${last.status}"
        else -> last.exit?.agentText ?: "reason ${last.reason}"
    }
}
