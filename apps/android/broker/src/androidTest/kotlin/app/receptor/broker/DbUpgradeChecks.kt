package app.receptor.broker

import app.receptor.broker.connection.createHistoryStore
import java.nio.file.Files
import app.receptor.broker.notify.Notices
import app.receptor.broker.phone.Places
import app.receptor.broker.storage.BrokerSchema
import app.receptor.broker.storage.Db
import app.receptor.broker.storage.Prefs
import app.receptor.broker.storage.SqlAuditStore
import app.receptor.broker.storage.SqlOAuthStore
import app.receptor.broker.storage.saveStored
import receptor.core.Clock
import receptor.core.connect.ConnectClient
import receptor.core.connect.FirstQuestion
import receptor.core.history.HistoryEvent
import receptor.core.features.Features
import android.app.Instrumentation
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import app.receptor.broker.upgrade.BrokerUpgrade
import kotlinx.coroutines.Job
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.cancelAndJoin
import receptor.core.ReceptorJson
import receptor.core.audit.AuditLog
import receptor.core.auth.Connection
import receptor.core.abilities.AbilityId
import receptor.core.policy.AgentMode
import receptor.core.policy.AgentRecord
import receptor.core.policy.ModeChoice
import receptor.core.prefs.StoredAgent
import receptor.core.prefs.StoredKey
import receptor.core.prefs.StoredNoticeList
import receptor.core.setup.SetupAttempt
import receptor.core.setup.SetupChoice
import receptor.core.setup.SetupPlace
import receptor.core.storage.SchemaFixture

object DbUpgradeChecks {
    private fun verifyCameraUpgrade(instrumentation: Instrumentation) {
        val version = BrokerUpgrade.CAMERA_ACCESS.fromVersion
        val fixture = FixtureDatabase(instrumentation.targetContext, FixtureDatabase.read(instrumentation.context, version))
        val camera = AbilityId.CAMERA
        val grant = StoredKey.AgentAbility(FIXTURE_CONNECTION, camera)
        val risk = StoredKey.Family.RISK.toKey(camera.key)
        val key = StoredKey.Family.AGENT.toKey(FIXTURE_CONNECTION)
        val full = AgentRecord.build(AgentMode.FULL_ACCESS)
        for (agent in listOf(full, full.copy(choice = ModeChoice.Custom))) {
            for (enabled in listOf("1", "0")) {
                fixture.create()
                try {
                    SQLiteDatabase.openDatabase(fixture.file.path, null, SQLiteDatabase.OPEN_READWRITE).use {
                        it.saveStored(key, StoredAgent.toStored(agent).dropLast(2) + ""","camera"]}""")
                        it.saveStored(StoredKey.Family.ABILITY.toKey(camera.key), "1")
                        it.saveStored(grant, "1")
                        it.saveStored(risk, enabled)
                    }
                    fixture.open().use { db ->
                        check(db.find(risk) == null)
                        check((db.find(grant) == "1") == (enabled == "1"))
                        check(StoredAgent.parse(db.find(key)) { error(it) } == agent)
                    }
                } finally {
                    fixture.delete()
                }
            }
        }
    }

    private const val KV_TABLE = "kv"
    private const val FIXTURE_CONNECTION = "c-fixture"
    private const val CONNECTIONS_TABLE = "connections"
    private const val FIXTURE_LAST_USED_AT = 1733700003000
    private val REWRITTEN_KEYS = mapOf(BrokerUpgrade.ADD_ACTIVITY_ITEMS to emptyList<String>(), BrokerUpgrade.SAVE_COLLECTED_AT to emptyList(),
        BrokerUpgrade.SAVE_SETUP_PLACE to StoredKey.Replaced.entries.map { it.value } + StoredKey.Fixed.SETUP_PLACE.value,
        BrokerUpgrade.CAMERA_ACCESS to emptyList())

    fun verify(instrumentation: Instrumentation) {
        for (version in BrokerSchema.OLDEST_UPGRADABLE_VERSION..BrokerSchema.VERSION) {
            verifyOpening(FixtureDatabase(instrumentation.targetContext, FixtureDatabase.read(instrumentation.context, version)))
        }
        verifySetupPlaceSaved(instrumentation)
        verifyCameraUpgrade(instrumentation)
        verifyUnreadableAppRulesAreKept(instrumentation)
        val newest = FixtureDatabase.read(instrumentation.context, BrokerSchema.VERSION)
        for (version in listOf(BrokerSchema.OLDEST_UPGRADABLE_VERSION - 1, BrokerSchema.VERSION + 1)) {
            verifyRefusing(FixtureDatabase(instrumentation.targetContext, SchemaFixture(version, newest.schema, newest.tables)))
        }
    }

    private fun verifySetupPlaceSaved(instrumentation: Instrumentation) {
        val choices = listOf(SetupChoice.Asked(FirstQuestion.RECENT_PETS), SetupChoice.App(ConnectClient.CHATGPT), SetupChoice.Computer)
        for (version in BrokerSchema.OLDEST_UPGRADABLE_VERSION..BrokerUpgrade.SAVE_SETUP_PLACE.fromVersion) {
            val fixture = FixtureDatabase(instrumentation.targetContext, FixtureDatabase.read(instrumentation.context, version))
            fixture.create()
            try {
                SQLiteDatabase.openDatabase(fixture.file.path, null, SQLiteDatabase.OPEN_READWRITE).use {
                    it.saveStored(StoredKey.Replaced.FIRST_QUESTION, "recent_pets")
                    it.saveStored(StoredKey.Replaced.GATEWAY_SIGN_IN_RETURN, "CHATGPT:false")
                    it.saveStored(StoredKey.Replaced.CONNECTING_ON_COMPUTER, "1")
                }
                fixture.open().use { db ->
                    val place = Prefs(db, { 0L }) { Features.BASE }.findSetupPlace()
                    check(place == SetupPlace(SetupAttempt(choices), isPutOff = true)) { "Set-up was lost on upgrade from $version" }
                    check(StoredKey.Replaced.entries.all { db.find(it) == null }) { "A replaced set-up row was kept" }
                }
            } finally {
                fixture.delete()
            }
        }
    }

    private fun verifyUnreadableAppRulesAreKept(instrumentation: Instrumentation) {
        val fixture = FixtureDatabase(instrumentation.targetContext, FixtureDatabase.read(instrumentation.context, BrokerSchema.VERSION))
        for (stored in listOf("", "\"\"", "null", "[]", "{", """{"p":"x"}""", "{}")) {
            fixture.create()
            try {
                SQLiteDatabase.openDatabase(fixture.file.path, null, SQLiteDatabase.OPEN_READWRITE).use {
                    it.saveStored(StoredKey.Fixed.APPS, stored)
                }
                fixture.open().use { db ->
                    check(Prefs(db, { 0L }) { Features.BASE }.apps().isEmpty())
                    check(db.find(StoredKey.Fixed.APPS) == stored)
                }
            } finally {
                fixture.delete()
            }
        }
    }

    private fun verifyOpening(fixture: FixtureDatabase) {
        fixture.create()
        val db = fixture.open()
        try {
            check(db.readableDatabase.version == BrokerSchema.VERSION) { "Fixture ${fixture.fixture.version} did not reach the current version" }
            if (fixture.fixture.version == BrokerSchema.VERSION) verifyHistoryOnUpgrade(fixture)
            val steps = BrokerUpgrade.entries.filter { it.fromVersion >= fixture.fixture.version }
            fixture.fixture.tables.forEach { (table, rows) -> verifyKept(db.readableDatabase, table, FixtureDatabase.toTextRows(rows), steps) }
            check(AuditLog(SqlAuditStore(db)) { 0 }.verify() == AuditLog.Verification(true, fixture.fixture.listAuditEntries().size.toLong(), null)) { "Audit chain broke on upgrade" }
            check(Prefs(db, { 0L }) { Features.BASE }.hasAcceptedTerms) { "The accepted agreement was lost on upgrade" }
            verifyReadByCurrentCode(db)
        } finally {
            db.close()
            fixture.delete()
        }
    }

    private fun verifyHistoryOnUpgrade(fixture: FixtureDatabase) = runBlocking {
        val directory = Files.createTempDirectory(fixture.file.parentFile!!.toPath(), "history").toFile()
        try {
            withTimeout(5_000) {
                val event = HistoryEvent.ProcessStarted(1, HistoryEvent.LastStop.UPDATED)
                val store = createHistoryStore(this, Clock { 1 }) { directory }
                store.history.record { event }
                check(store.events.first { it.isNotEmpty() } == listOf(event))
                val second = HistoryEvent.PowerChanged(2, true, false)
                store.history.record { second }
                val saved = listOf(event, second)
                check(store.events.first { it.size == 2 } == saved)
                coroutineContext[Job]!!.children.toList().forEach { it.cancelAndJoin() }
                val file = directory.listFiles()!!.single()
                file.appendText("\n" + second.toRow().dropLast(3))
                val reopened = createHistoryStore(this, Clock { 1 }) { directory }
                check(reopened.events.first { it.isNotEmpty() } == saved)
                check(file.readLines() == saved.map { it.toRow() })
                check(reopened.clear())
                coroutineContext[Job]!!.children.toList().forEach { it.cancelAndJoin() }
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    private fun verifyKept(db: SQLiteDatabase, table: String, before: List<Map<String, String?>>, steps: List<BrokerUpgrade>) {
        val after = FixtureDatabase.listRows(db, table)
        if (table == CONNECTIONS_TABLE && BrokerUpgrade.SAVE_COLLECTED_AT in steps) return verifyCollectedAtSaved(before, after)
        val rewritten = if (table == KV_TABLE) steps.flatMap(REWRITTEN_KEYS::getValue).toSet() else emptySet()
        check(after.filterNot { it["k"] in rewritten } == before.filterNot { it["k"] in rewritten }) { "Rows in $table changed on upgrade" }
    }

    private fun verifyCollectedAtSaved(before: List<Map<String, String?>>, after: List<Map<String, String?>>) {
        fun listConnections(rows: List<Map<String, String?>>) = rows.map { ReceptorJson.decodeFromString(Connection.serializer(), it.getValue("json")!!) }
        check(listConnections(after) == listConnections(before).map { it.copy(collectedAt = FIXTURE_LAST_USED_AT) }) { "Collected time not saved on upgrade" }
        check(after.map { it - "json" } == before.map { it - "json" }) { "Connection rows changed on upgrade" }
    }

    private fun verifyReadByCurrentCode(db: Db) {
        val store = SqlOAuthStore(db, StoredRowsChecks.buildSandboxes(db))
        check(store.connections().map { it.id } == listOf(FIXTURE_CONNECTION)) { "Connection not read after upgrade" }
        check(store.connections().single().kind == receptor.core.auth.ConnectionKind.OAuth)
        check(store.clients().size == 1) { "Client not read after upgrade" }
        check(Prefs(db, { 0L }) { Features.BASE }.findAgent(FIXTURE_CONNECTION) != null) { "Agent mode not read after upgrade" }
        check(Places.fences(db, FIXTURE_CONNECTION).size == 1) { "Geofence not read after upgrade" }
        val notices = StoredNoticeList.parse(db.find(StoredKey.Fixed.NOTICES), Notices.Notice.serializer()) { error("Notices unreadable after upgrade") }
        check(notices.isNotEmpty()) { "Notices not read after upgrade" }
    }

    private fun verifyRefusing(fixture: FixtureDatabase) {
        fixture.create()
        val db = fixture.open()
        try {
            val refused = runCatching { db.readableDatabase }.exceptionOrNull()
            check(refused is SQLiteException) { "Version ${fixture.fixture.version} opened instead of being refused" }
        } finally {
            db.close()
        }
        SQLiteDatabase.openDatabase(fixture.file.path, null, SQLiteDatabase.OPEN_READONLY).use { kept ->
            check(kept.version == fixture.fixture.version) { "A refused database changed version" }
            fixture.fixture.tables.forEach { (table, rows) ->
                check(FixtureDatabase.listRows(kept, table) == FixtureDatabase.toTextRows(rows)) { "A refused database lost rows in $table" }
            }
        }
        fixture.delete()
    }
}
