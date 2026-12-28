package app.receptor.broker

import app.receptor.broker.commands.AuditList
import app.receptor.broker.events.EventsList
import app.receptor.broker.events.EventsWait
import app.receptor.broker.events.TriggerList
import app.receptor.broker.events.TriggerRemove
import app.receptor.broker.events.Triggers
import app.receptor.broker.health.HealthDelete
import app.receptor.broker.health.HealthStore
import app.receptor.broker.health.HealthWrite
import receptor.core.modules.places.PlacesEvent
import app.receptor.broker.phone.FilesLinks
import app.receptor.broker.phone.FilesRevoke
import app.receptor.broker.phone.LocGeofenceList
import app.receptor.broker.phone.LocGeofenceRemove
import app.receptor.broker.phone.LocHistory
import app.receptor.broker.phone.LocTrack
import app.receptor.broker.phone.Places
import app.receptor.broker.storage.SqlOAuthStore
import receptor.core.abilities.AbilityId
import receptor.core.events.EventKind
import receptor.core.events.Webhooks
import android.util.Log
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.response.ReadRecordsResponse
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import receptor.core.Exit
import receptor.core.ReceptorJson
import receptor.core.audit.AuditAction
import receptor.core.auth.Connection
import receptor.core.cli.Caller
import receptor.core.cli.Command
import receptor.core.cli.CommandRegistry
import receptor.core.files.LinkKind
import receptor.core.policy.AgentMode
import receptor.core.policy.AgentRecord
import receptor.core.prefs.StoredKey.Family
import receptor.core.wire.BrokerRequest
import java.lang.reflect.Proxy
import java.time.Duration
import java.time.Instant

object ConnectionRecordsChecks {
    private const val HIDDEN_LATER = "test.app.hidden.later"
    private const val NEVER_HIDDEN = "test.app.never.hidden"

    suspend fun verify(app: BrokerApp): Int {
        val a = app.ids.short(8)
        val b = app.ids.short(8)
        val store = SqlOAuthStore(app.db, app.sandboxes)
        for (id in listOf(a, b)) {
            app.createTestConnection(id)
        }
        val triggerName = "named-$a"
        val trigger = Triggers.Trigger(a, triggerName, "boot", emptyList(), null, null, "webhook", "https://example.test",
            Webhooks.newSecret(app.fillRandomBytes), 1, a, 0, null, 0, true)
        val link = app.links.create(LinkKind.Known.SHARE, "/test", null, 60_000, false, 0, a)
        val other = app.links.create(LinkKind.Known.SHARE, "/other", null, 60_000, false, 0, b)
        try {
            app.triggers.add(trigger)
            app.audit.record(a, AuditAction.TRIGGER_FIRE, a)
            check(dispatch(AuditList(app), b).out.ids("actor").none { it == a })
            check(dispatch(AuditList(app), a).out.ids("actor") == listOf(a))
            check(dispatch(AuditList(app), a, "--mine").exit == Exit.USAGE)
            check(a !in dispatch(TriggerList(app), b).out.ids("id"))
            check(dispatch(TriggerRemove(app), b, a).exit != Exit.OK)
            check(dispatch(TriggerRemove(app), b, triggerName).exit != Exit.OK)
            check(a in dispatch(TriggerList(app), a).out.ids("id"))
            val prefix = link.token.take(8)
            check(prefix !in dispatch(FilesLinks(app), b).out.ids("id"))
            check(dispatch(FilesRevoke(app), b, prefix).exit != Exit.OK)
            check(dispatch(FilesRevoke(app), b, "all").exit == Exit.OK)
            check(prefix in dispatch(FilesLinks(app), a).out.ids("id"))
            check(app.links.find(other.token) == null)
            val remaining = app.links.create(LinkKind.Known.SHARE, "/remaining", null, 60_000, false, 0, b)

            Places.addFence(app, a, a, 0.0, 0.0, 150.0)
            check(a !in dispatch(LocGeofenceList(app), b).out.ids("name"))
            check(dispatch(LocGeofenceRemove(app), b, a).exit != Exit.OK)
            check(a in dispatch(LocGeofenceList(app), a).out.ids("name"))

            verifyTriggerResult(app, a, b, triggerName)
            verifyHealth(app, a, b)
            verifyHealthUndoCopies(app, a)
            verifyEvents(app, a, b)
            verifyHiddenAppEvents(app, a)
            check(dispatch(TriggerRemove(app), a, triggerName).exit == Exit.OK)
            check(a !in dispatch(TriggerList(app), a).out.ids("id"))

            check(app.disconnect(a))
            check(app.links.find(link.token) == null)
            check(app.links.find(remaining.token) != null)
            check(Places.fences(app.db, a).isEmpty())
            check(app.db.find(Family.TRACK_EVERY_MS.toKey(a)) == null)
            return 7
        } finally {
            Places.removeFence(app, a, a)
            store.deleteConnection(a)
            store.deleteConnection(b)
        }
    }

    private suspend fun verifyTriggerResult(app: BrokerApp, a: String, b: String, triggerName: String) {
        val rpc = buildFrontShellRpc(app, "connectionrecords")
        app.access.markOpened()
        app.events.record(EventKind.BOOT)
        val runs = rpc.call(BrokerRequest.NextTrigger(1000)).jsonArray
        check(runs.size == 1) { "Expected one trigger run, got ${runs.size} after ${app.audit.recent(3).map { "${it.action} ${it.detail}" }}" }
        val runId = runs.single().jsonObject.getValue("id").jsonPrimitive.content
        val request = BrokerRequest.parse("trigger.result", buildJsonObject {
            put("run_id", runId)
            put("connection", b)
            put("name", "Untrusted")
            put("detail", "OK")
        })
        check(rpc.call(request) == JsonPrimitive(true))
        check(rpc.call(request) == JsonPrimitive(false))
        val result = app.audit.recent(1).single()
        check(result.actor == a && result.action == AuditAction.TRIGGER_RESULT.key && result.detail == "$triggerName: OK")
    }

    private suspend fun verifyEvents(app: BrokerApp, a: String, b: String) {
        val keyA = Family.TRACK_EVERY_MS.toKey(a)
        val keyB = Family.TRACK_EVERY_MS.toKey(b)
        app.db.save(keyA, "120000")
        app.db.save(keyB, "60000")
        check(dispatch(LocTrack(app), b, "--off").exit == Exit.OK)
        check(app.db.find(keyB) == null && app.db.find(keyA) == "120000")

        val wasLocationOn = app.prefs.isAbilityOn(AbilityId.LOCATION)
        app.prefs.setAbility(AbilityId.LOCATION, true)
        try {
            val before = app.events.lastSeq().toString()
            val shared = app.events.record(EventKind.LOCATION)
            Places.record(app, a, null, PlacesEvent.Fix(12.0, 34.0, app.clock.now(), "test", null, null, null, null))
            val own = app.events.lastSeq()
            check(dispatch(EventsList(app), a, "--type", "location", "--since", before).out.ids("seq") == listOf(shared.toString(), own.toString()))
            check(dispatch(EventsList(app), b, "--type", "location", "--since", before).out.ids("seq") == listOf(shared.toString()))
            check(dispatch(EventsWait(app), b, "--type", "location", "--since", before, "--timeout", "1").out.ids("seq") == listOf(shared.toString()))
            check(own.toString() in dispatch(LocHistory(app), a).out.ids("seq"))
            check(own.toString() !in dispatch(LocHistory(app), b).out.ids("seq"))
            app.prefs.setAgentAbility(b, AbilityId.LOCATION, false)
            check(dispatch(EventsList(app), b, "--type", "location", "--since", before).out.ids("seq").isEmpty())
            check(app.events.record(EventKind.LOCATION, connectionId = b) == -1L)
        } finally {
            app.prefs.setAbility(AbilityId.LOCATION, wasLocationOn)
        }
    }

    private suspend fun verifyHiddenAppEvents(app: BrokerApp, agent: String) {
        val wereNotificationsOn = app.prefs.isAbilityOn(AbilityId.NOTIFICATIONS)
        app.prefs.setAbility(AbilityId.NOTIFICATIONS, true)
        try {
            val before = app.events.lastSeq().toString()
            val seen = app.events.record(EventKind.NOTIFICATION_POSTED, HIDDEN_LATER)
            val other = app.events.record(EventKind.NOTIFICATION_POSTED, NEVER_HIDDEN)
            suspend fun readSeqs() = dispatch(EventsList(app), agent, "--type", EventKind.NOTIFICATION_POSTED.type, "--since", before).out.ids("seq")
            check(readSeqs() == listOf(seen.toString(), other.toString()))
            app.denyList.hide(HIDDEN_LATER)
            check(readSeqs() == listOf(other.toString()))
            app.denyList.show(HIDDEN_LATER)
            check(readSeqs() == listOf(seen.toString(), other.toString()))
        } finally {
            app.denyList.show(HIDDEN_LATER)
            app.prefs.setAbility(AbilityId.NOTIFICATIONS, wereNotificationsOn)
        }
    }

    private suspend fun verifyHealth(app: BrokerApp, a: String, b: String) {
        val client = Proxy.newProxyInstance(HealthConnectClient::class.java.classLoader, arrayOf(HealthConnectClient::class.java)) { _, method, _ ->
            error("Unexpected Health Connect call: ${method.name}")
        } as HealthConnectClient
        app.health.keep("weight", a, a, { key -> if (key == "kg") "70" else null }, HealthWrite.OPTION_NAMES)
        try {
            val write = dispatch(HealthWrite(app) { client }, b, "weight", "--id", a, "--kg", "80")
            check(ReceptorJson.parseToJsonElement(write.err).jsonObject.getValue("error") == JsonPrimitive("not-found"))
            val delete = HealthDelete(app) { client to WeightRecord::class }
            check(dispatch(delete, b, "weight", "--id", a).exit == Exit.OK)
            check(dispatch(delete, b, "weight", "--since", "24h").exit == Exit.OK)
            check(app.health.findOwner("weight", a) == a)
            check(app.health.copy("weight", a)?.get("kg") == "70")
        } finally {
            app.health.forget("weight", a)
        }
    }

    private suspend fun verifyHealthUndoCopies(app: BrokerApp, connectionId: String) {
        val noRecords = ReadRecordsResponse::class.java.declaredConstructors.single { it.parameterCount == 2 }.apply { isAccessible = true }.newInstance(emptyList<Any>(), null)
        val client = Proxy.newProxyInstance(HealthConnectClient::class.java.classLoader, arrayOf(HealthConnectClient::class.java)) { _, method, _ ->
            when (method.name) {
                "readRecords" -> noRecords
                "insertRecords" -> null
                else -> error("Unexpected Health Connect call: ${method.name}")
            }
        } as HealthConnectClient
        val id = "undo-$connectionId"
        try {
            val written = dispatch(HealthWrite(app) { client }, connectionId, "weight", "--id", id, "--kg", "70", "--time", "2h")
            check(written.exit == Exit.OK) { "Health write failed: ${written.err}" }
            val time = checkNotNull(app.health.copy("weight", id)?.get("time"))
            val age = Duration.between(Instant.parse(time), Instant.now())
            check(age in Duration.ofMinutes(119)..Duration.ofMinutes(121)) { "The undo copy kept $time" }
            val first = HealthStore.Item("weight", id, null, connectionId)
            val second = first.copy(before = mapOf("kg" to "70", "time" to time))
            val undo = checkNotNull(app.health.undo(checkNotNull(app.health.remember("changed", listOf(first, second)))))
            check(undo.listLatestFirst() == listOf(second, first))
        } finally {
            app.health.forget("weight", id)
        }
    }

    private fun String.ids(key: String) = lineSequence().filter { it.isNotBlank() }.map {
        ReceptorJson.parseToJsonElement(it).jsonObject.getValue(key).jsonPrimitive.content
    }.toList()

    private data class Reply(val exit: Int, val out: String, val err: String)

    private suspend fun dispatch(command: Command, connectionId: String, vararg args: String): Reply {
        val io = RecordingIo()
        val registry = CommandRegistry({ Log.w("ReceptorCommands", it) }) { null }.apply { add(command) }
        val exit = registry.dispatch(command.name.split(' ') + args + "--json", Caller(connectionId, "Test", grant = ""), io)
        return Reply(exit, io.stdout.toString(), io.stderr.toString())
    }
}

internal fun BrokerApp.createTestConnection(id: String) {
    SqlOAuthStore(db, sandboxes).putConnection(Connection(id, id, "Test", redirectUri = "", grant = ids.token(), createdAt = 0, lastUsedAt = 0))
    check(prefs.saveAgent(id, AgentRecord.build(AgentMode.CAREFUL)))
}
