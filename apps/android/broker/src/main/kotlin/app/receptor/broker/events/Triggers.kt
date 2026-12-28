package app.receptor.broker.events

import app.receptor.broker.abilities.Abilities
import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import app.receptor.broker.CronReceiver
import app.receptor.broker.storage.Db
import app.receptor.broker.agents.OwnerPermissions
import receptor.core.audit.AuditAction
import receptor.core.cli.TriggerInput
import receptor.core.mcp.NoShell
import receptor.core.sandbox.NoSandbox
import receptor.core.sandbox.SandboxAssignment
import receptor.core.events.EventKind
import receptor.core.events.WebhookSite
import receptor.core.events.WebhookSkip
import receptor.core.policy.InternetAccess
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.ContentValues
import android.content.Intent
import android.database.Cursor
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.ReceptorJson
import receptor.core.auth.Connection
import receptor.core.events.Cron
import receptor.core.events.CronShape
import receptor.core.wire.PeerInstance
import receptor.core.wire.TriggerRun
import receptor.core.policy.RuntimeTaint
import receptor.core.events.EventFilter
import java.time.LocalTime
import java.util.concurrent.ConcurrentHashMap

private const val TRIGGER_RATE_WINDOW_MS = 60_000L

class Triggers(private val app: BrokerApp, private val database: Db = app.db) {
    data class Trigger(
        val id: String,
        val name: String,
        val on: String,
        val filter: List<String>,
        val cron: String?,
        val nextAt: Long?,
        val action: String,
        val target: String,
        val secret: String?,
        val timeoutS: Int,
        val connectionId: String,
        val created: Long,
        val lastRun: Long?,
        val runs: Int,
        val isOwnerApproved: Boolean,
    )

    private class Run(val id: String, val trigger: Trigger, val event: JsonObject)

    private data class Delivered(val trigger: Trigger, val presenter: PeerInstance, val expiresAt: Long)

    private data class RunningScript(val connectionId: String, val runId: String)

    private val runningScripts = ConcurrentHashMap<String, RunningScript>()
    private val delivered = mutableMapOf<String, Delivered>()
    private val queue = Channel<Run>(capacity = 1000)
    private val recent = ConcurrentHashMap<String, ArrayDeque<Long>>()

    fun add(t: Trigger) {
        val values = ContentValues().apply {
            put("id", t.id); put("name", t.name); put("on_type", t.on)
            put("filter", ReceptorJson.encodeToString(ListSerializer(String.serializer()), t.filter))
            put("cron", t.cron); t.nextAt?.let { put("next_at", it) }
            put("action", t.action); put("target", t.target); put("secret", t.secret); put("timeout_s", t.timeoutS)
            put("connection_id", t.connectionId); put("created", t.created)
            put("owner_approved", if (t.isOwnerApproved) 1 else 0)
        }
        database.writeForConnection(t.connectionId) { database.writableDatabase.insertOrThrow("triggers", null, values) }
        scheduleAlarm()
        app.changed()
    }

    fun all(): List<Trigger> = list(null)

    fun list(connectionId: String?): List<Trigger> {
        val (where, args) = if (connectionId == null) "" to null else "WHERE connection_id = ?" to arrayOf(connectionId)
        return database.readableDatabase.rawQuery("SELECT $COLS FROM triggers $where ORDER BY created", args).use { c ->
            buildList { while (c.moveToNext()) add(read(c)) }
        }
    }

    fun remove(connectionId: String, idOrName: String): Int {
        val n = database.writableDatabase.delete("triggers", "connection_id = ? AND (id = ? OR name = ?)", arrayOf(connectionId, idOrName, idOrName))
        if (n > 0) {
            scheduleAlarm()
            app.changed()
        }
        return n
    }

    fun removeById(id: String) {
        database.writableDatabase.delete("triggers", "id = ?", arrayOf(id))
        scheduleAlarm()
        app.changed()
    }

    fun onEvent(e: Events.Event) {
        for (t in list(e.connectionId)) {
            if (t.on == "cron" || !EventFilter.typeMatches(t.on, e.type)) continue
            if (!EventFilter.parse(t.filter).matches(e.type, e.data)) continue
            if (recordSkipWhenEventUnreadable(t, e)) continue
            fire(t, e.toJson())
        }
    }

    fun fireDue() {
        val now = System.currentTimeMillis()
        for (t in all()) {
            if (t.cron == null || t.nextAt == null || t.nextAt > now) continue
            fire(t, buildJsonObject {
                put("type", "cron")
                put("time", java.time.Instant.ofEpochMilli(t.nextAt).toString())
                put("cron", t.cron)
            })
            val next = Cron.parse(t.cron).next(now)
            database.writableDatabase.update("triggers", ContentValues().apply { put("next_at", next) }, "id = ?", arrayOf(t.id))
        }
        scheduleAlarm()
    }

    private fun findConnectionOrRecordSkip(t: Trigger): Connection? {
        val connection = app.auth.connection(t.connectionId)
        if (app.agentPauses.isPaused(t.connectionId)) {
            app.audit.record(t.connectionId, AuditAction.TRIGGER_SKIP, "${t.name}: its agent is paused")
            return null
        }
        if (connection == null) app.audit.record(t.connectionId, AuditAction.TRIGGER_SKIP, "${t.name}: its connection is gone or access is off")
        return connection
    }

    private fun recordSkipWhenShellOff(t: Trigger): Boolean {
        val skip = t.action == TriggerInput.Action.RUN && OwnerPermissions.findAgent(app, t.connectionId)?.settings?.code?.runsCode != true
        if (skip) app.audit.record(t.connectionId, AuditAction.TRIGGER_SKIP, "${t.name}: ${NoShell.TRIGGER_SKIPPED}")
        return skip
    }

    fun checkWebhookSite(connectionId: String, url: String): WebhookSite {
        val internet = OwnerPermissions.findAgent(app, connectionId)?.settings?.internet ?: InternetAccess.OFF
        return WebhookSite.check(url, internet, app.prefs.allowedSites(), app.prefs.blockedSites())
    }

    private fun recordSkipWhenWebhookRefused(t: Trigger): Boolean {
        if (t.action != TriggerInput.Action.WEBHOOK) return false
        val agent = OwnerPermissions.findAgent(app, t.connectionId)?.settings
        val skip = WebhookSkip.find(agent, checkWebhookSite(t.connectionId, t.target), t.isOwnerApproved) ?: return false
        app.audit.record(t.connectionId, AuditAction.TRIGGER_SKIP, "${t.name}: ${skip.reason}")
        return true
    }

    private fun recordSkipWhenEventUnreadable(t: Trigger, e: Events.Event): Boolean {
        val skip = !EventKind.isReadableWith(e.type, Abilities.listChosenForAgent(app, t.connectionId))
        if (skip) app.audit.record(t.connectionId, AuditAction.TRIGGER_SKIP, "${t.name}: the ability its events need is off for its agent")
        return skip
    }

    private fun findSandboxOrRecordSkip(t: Trigger): SandboxAssignment? {
        val sandbox = app.sandboxes.findOrAssign(t.connectionId)
        if (sandbox == null) app.audit.record(t.connectionId, AuditAction.TRIGGER_SKIP, "${t.name}: ${NoSandbox.TRIGGER_SKIPPED}")
        return sandbox
    }

    private fun fire(t: Trigger, event: JsonObject) {
        findConnectionOrRecordSkip(t) ?: return
        if (recordSkipWhenShellOff(t) || recordSkipWhenWebhookRefused(t)) return
        val now = System.currentTimeMillis()
        val times = recent.getOrPut(t.id) { ArrayDeque() }
        synchronized(times) {
            while (times.isNotEmpty() && now - times.first() > TRIGGER_RATE_WINDOW_MS) times.removeFirst()
            if (times.size >= MAX_PER_MINUTE) {
                app.audit.record(t.connectionId, AuditAction.TRIGGER_THROTTLED, t.name, "skipped")
                return
            }
            times.addLast(now)
        }
        database.writableDatabase.execSQL("UPDATE triggers SET runs = runs + 1, last_run = ? WHERE id = ?", arrayOf<Any>(now, t.id))
        app.changed()
        val run = Run(app.ids.short(8), t, event)
        if (queue.trySend(run).isFailure) app.audit.record(t.connectionId, AuditAction.TRIGGER_DROPPED, t.name, "queue full")
        else app.audit.record(t.connectionId, AuditAction.TRIGGER_FIRE, "${t.name} (${t.action} ${t.target.take(200)})")
    }

    suspend fun next(timeoutMs: Long, presenter: PeerInstance): List<TriggerRun> {
        val first = withTimeoutOrNull(timeoutMs) { queue.receive() } ?: return emptyList()
        val taken = buildList {
            add(first)
            while (size < 20) add(queue.tryReceive().getOrNull() ?: break)
        }
        return taken.mapNotNull { createTriggerRunOrRecordSkip(it, presenter) }
    }

    private fun createTriggerRunOrRecordSkip(run: Run, presenter: PeerInstance): TriggerRun? = synchronized(app.agentPauses) {
        val t = run.trigger
        val connection = findConnectionOrRecordSkip(t) ?: return@synchronized null
        if (recordSkipWhenShellOff(t) || recordSkipWhenWebhookRefused(t)) return@synchronized null
        val allowedSite = if (t.action == TriggerInput.Action.WEBHOOK) (checkWebhookSite(t.connectionId, t.target) as? WebhookSite.Allowed)?.matched else null
        val sandbox = if (t.action == TriggerInput.Action.RUN) findSandboxOrRecordSkip(t) ?: return@synchronized null else null
        BrokerLog.catchAndRecordFailure("Trigger run creation failed") {
            TriggerRun.create(run.id, t.id, t.name, t.action, t.target, t.timeoutS, t.secret, run.event, connection.grant, presenter, sandbox, app.callGrants, app.ids, app.clock, allowedSite)
        }.onFailure {
            app.audit.record(t.connectionId, AuditAction.TRIGGER_SKIP, "${t.name}: the run could not be prepared")
        }.getOrNull()?.also {
            if (it is TriggerRun.Script) markScriptStarted(it, t.connectionId, presenter)
            synchronized(delivered) {
                val now = app.clock.now()
                delivered.values.removeAll { it.expiresAt <= now }
                delivered[run.id] = Delivered(t, presenter, now + RESULT_WINDOW_MS)
            }
        }
    }

    private fun markScriptStarted(script: TriggerRun.Script, connectionId: String, presenter: PeerInstance) {
        runningScripts[script.callGrant] = RunningScript(connectionId, script.id)
        RuntimeTaint.markTriggerScriptStarted(app.sessions, connectionId, script.id, script.command, presenter)
    }

    fun markScriptEnded(callGrant: String) {
        runningScripts.remove(callGrant)?.let { app.sessions.markJobEnded(it.connectionId, it.runId) }
    }

    fun recordResult(runId: String, presenter: PeerInstance, detail: String?, outcome: String): Boolean {
        val run = synchronized(delivered) {
            val run = delivered[runId]
            if (run?.presenter != presenter || run.expiresAt <= app.clock.now()) null else delivered.remove(runId)
        }
        if (run == null) {
            BrokerLog.recordFailure("Trigger result has no matching run")
            return false
        }
        app.audit.record(run.trigger.connectionId, AuditAction.TRIGGER_RESULT, "${run.trigger.name}: $detail", outcome)
        return true
    }

    fun scheduleAlarm() {
        val next = all().mapNotNull { it.nextAt }.minOrNull()
        val am = app.getSystemService(AlarmManager::class.java)
        val pi = PendingIntent.getBroadcast(app, 0, Intent(app, CronReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        if (next == null) { am.cancel(pi); return }
        if (am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pi)
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pi)
    }

    private fun read(c: Cursor) = Trigger(
        id = c.getString(0), name = c.getString(1), on = c.getString(2),
        filter = ReceptorJson.decodeFromString(ListSerializer(String.serializer()), c.getString(3)),
        cron = c.getString(4), nextAt = if (c.isNull(5)) null else c.getLong(5),
        action = c.getString(6), target = c.getString(7), secret = c.getString(8), timeoutS = c.getInt(9),
        connectionId = c.getString(10), created = c.getLong(11), lastRun = if (c.isNull(12)) null else c.getLong(12), runs = c.getInt(13), isOwnerApproved = c.getInt(14) == 1,
    )

    companion object {
        private const val COLS = "id, name, on_type, filter, cron, next_at, action, target, secret, timeout_s, connection_id, created, last_run, runs, owner_approved"
        private const val RESULT_WINDOW_MS = 5 * 60_000L
        const val MAX_PER_MINUTE = 30

        private val EVENTS = mapOf(
            EventKind.POWER_CONNECTED to "when power is connected", EventKind.POWER_DISCONNECTED to "when power is disconnected",
            EventKind.SMS_RECEIVED to "when a text arrives", EventKind.NOTIFICATION_POSTED to "when a notification arrives",
            EventKind.CALL_STATE to "when a call starts or ends", EventKind.SCREEN_ON to "when the screen turns on", EventKind.SCREEN_OFF to "when the screen turns off",
            EventKind.UNLOCKED to "when the phone is unlocked", EventKind.BOOT to "when the phone starts", EventKind.GEOFENCE_ENTER to "when the phone arrives at a place",
            EventKind.GEOFENCE_EXIT to "when the phone leaves a place", EventKind.NETWORK_CONNECTED to "when the phone connects to a network",
            EventKind.BLUETOOTH_CONNECTED to "when a Bluetooth device connects", EventKind.BATTERY_LOW to "when the battery is low",
        )

        fun whenInWords(on: String, getText: (Int, List<Any>) -> String, clockText: (LocalTime) -> String): String {
            if (on.startsWith("cron:")) return toScheduleText(CronShape.toShape(on.removePrefix("cron:")), getText, clockText).replaceFirstChar { it.lowercase() }
            return EventKind.find(on)?.let(EVENTS::get) ?: "on $on"
        }

        fun json(t: Trigger) = buildJsonObject {
            put("id", t.id)
            put("name", t.name)
            put("on", if (t.cron != null) "cron:${t.cron}" else t.on)
            if (t.filter.isNotEmpty()) put("match", JsonArray(t.filter.map(::JsonPrimitive)))
            put("action", t.action)
            put("target", t.target)
            t.nextAt?.let { put("next", java.time.Instant.ofEpochMilli(it).toString()) }
            put("runs", t.runs)
            t.lastRun?.let { put("last_run", java.time.Instant.ofEpochMilli(it).toString()) }
        }
    }
}
