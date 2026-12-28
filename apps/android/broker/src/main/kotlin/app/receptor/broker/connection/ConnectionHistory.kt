package app.receptor.broker.connection

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import android.os.SystemClock
import android.util.AtomicFile
import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.plus
import receptor.core.Clock
import receptor.core.history.History
import receptor.core.history.HistoryEvent
import receptor.core.history.HistoryEvent.LastStop
import receptor.core.history.HistoryStore

internal fun createHistoryStore(app: BrokerApp): HistoryStore =
    createHistoryStore(app.scope, app.clock) { app.noBackupFilesDir }

internal fun createHistoryStore(scope: CoroutineScope, clock: Clock, directory: () -> File): HistoryStore {
    val file by lazy { AtomicFile(File(directory(), "connection-history.jsonl")) }
    return HistoryStore(scope + Dispatchers.IO, clock, BrokerLog::recordFailure, {
        if (file.baseFile.exists()) file.openRead().bufferedReader().use { it.readLines() } else emptyList()
    }, append = { lines ->
        val target = file.baseFile
        val separator = if (target.length() > 0) "\n" else ""
        target.appendText(lines.joinToString("\n", prefix = separator))
    }, replace = { lines ->
        val stream = file.startWrite()
        try {
            stream.write(lines.joinToString("\n").toByteArray())
            file.finishWrite(stream)
        } catch (failure: Throwable) {
            file.failWrite(stream)
            throw failure
        }
    }, elapsed = Clock(SystemClock::elapsedRealtime))
}

internal fun BrokerApp.watchConnectionHistory() {
    val sink = connectionHistory.history
    val last = BrokerLog.catchAndRecordFailure("Previous exit unavailable") {
        val previous = ProcessExits.findLast(this)
        when (previous?.exit) {
            null -> if (previous == null) LastStop.FIRST_START else LastStop.UNKNOWN
            ProcessExit.LOW_MEMORY -> LastStop.LOW_MEMORY
            ProcessExit.PACKAGE_CHANGED -> LastStop.UPDATED
            ProcessExit.USER_REQUESTED, ProcessExit.USER_STOPPED -> LastStop.STOPPED_BY_OWNER
            ProcessExit.CRASH -> LastStop.CRASH
            ProcessExit.NOT_RESPONDING -> LastStop.NOT_RESPONDING
            ProcessExit.EXCESSIVE_RESOURCE_USAGE, ProcessExit.FROZEN, ProcessExit.PERMISSION_CHANGE -> LastStop.STOPPED_BY_SYSTEM
            else -> LastStop.UNKNOWN
        }
    }.getOrDefault(LastStop.UNKNOWN)
    sink.record { HistoryEvent.ProcessStarted(it, last) }
    val power = getSystemService(PowerManager::class.java)
    val changes = PowerHistory(sink)
    fun recordPower() = changes.record(power.isPowerSaveMode, power.isDeviceIdleMode)
    recordPower()
    registerReceiver(object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = recordPower()
    }, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED).apply {
        addAction(PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED)
    }, Context.RECEIVER_NOT_EXPORTED)
}

internal class PowerHistory(private val sink: History) {
    private var previous = false to false

    fun record(saver: Boolean, idle: Boolean) {
        val state = saver to idle
        if (state == previous) return
        previous = state
        sink.record { HistoryEvent.PowerChanged(it, saver, idle) }
    }
}
