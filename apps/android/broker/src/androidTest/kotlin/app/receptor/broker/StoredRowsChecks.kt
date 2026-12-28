package app.receptor.broker

import app.receptor.broker.remote.Links
import app.receptor.broker.risk.DenyList
import app.receptor.broker.sandbox.SandboxAssignmentStore
import app.receptor.broker.sandbox.SandboxAssignments
import app.receptor.broker.storage.BrokerSchema
import app.receptor.broker.storage.Db
import app.receptor.broker.storage.Prefs
import app.receptor.broker.storage.SqlAuditStore
import app.receptor.broker.storage.SqlOAuthStore
import receptor.core.features.Feature
import receptor.core.features.Features
import receptor.core.abilities.AbilityId
import receptor.core.files.LinkKind
import receptor.core.prefs.StoredKey
import receptor.core.prefs.StoredKey.Fixed
import android.content.ContentValues
import android.content.Context
import receptor.core.audit.AuditEntry
import receptor.core.auth.AuthCode
import receptor.core.auth.Connection
import receptor.core.auth.OAuthClient
import receptor.core.auth.RefreshReplay
import receptor.core.auth.TokenRecord
import receptor.core.policy.AgentMode
import receptor.core.policy.AgentRecord
import receptor.core.notifications.WideAccess

object StoredRowsChecks {
    fun verify(db: Db, context: Context) {
        check(db.readableDatabase.version == BrokerSchema.VERSION)
        check(listTableNames(db) == setOf("clients", "connections", "codes", "tokens", "audit", "kv", "links", "events", "triggers", "geofences", "health_copies", "undo", "activity_items", "activity_links"))
        check(listIndexNames(db) == setOf("audit_actor", "events_type", "activity_items_link"))
        val store = SqlOAuthStore(db, buildSandboxes(db))
        check(store.client("missing") == null)
        check(store.connection("missing") == null)
        check(store.token("missing") == null)
        val client = OAuthClient("boundary-client", "Test", listOf("https://example.test/callback"), createdAt = -1)
        val connection = Connection("boundary-connection", client.clientId, client.clientName, client.redirectUris.first(), "synthetic-grant", 0, -1)
        val code = AuthCode("synthetic-code", connection.id, client.clientId, connection.redirectUri, "synthetic-challenge", null, Long.MAX_VALUE)
        val token = TokenRecord("synthetic-token", TokenRecord.Kind.REFRESH, connection.id, "arbitrary-resource", Long.MIN_VALUE)
        store.putClient(client)
        store.putConnection(connection)
        store.putCode(code)
        store.putToken(token)
        check(store.client(client.clientId) == client)
        check(store.connection(connection.id) == connection)
        check(store.connectionByGrant(connection.grant) == connection)
        check(store.connections() == listOf(connection))
        check(store.takeCode(code.codeHash) == code)
        check(store.takeCode(code.codeHash) == null)
        check(store.token(token.tokenHash) == token)
        val replay = RefreshReplay("synthetic-access-hash", "synthetic-refresh-hash", "synthetic-sealed-reply")
        store.markRefreshUsed(token.tokenHash, replay)
        check(store.token(token.tokenHash) == token.copy(kind = TokenRecord.Kind.USED_REFRESH, replay = replay))
        verifySignedInRows(store)
        verifyWideAccessRows(db, store, connection)
        val prefs = Prefs(db, { 0L }) { Features.BASE }
        val limited = connection.copy(
            id = "key-connection", grant = "key-grant", path = receptor.core.auth.SignInPath.WebAddress,
            kind = receptor.core.auth.ConnectionKind.Key(AgentMode.CAREFUL.key, "key-hash"),
        )
        store.putConnection(limited)
        check(store.connection(limited.id) == limited)
        val readOnly = AgentRecord.build(AgentMode.READ_ONLY)
        check(prefs.saveAgent(limited.id, readOnly))
        check(!prefs.saveAgentIfUnchanged(limited.id, readOnly, AgentRecord.build(AgentMode.TRUSTED)))
        check(!prefs.saveAgent(limited.id, AgentRecord.build(AgentMode.FULL_ACCESS)))
        check(prefs.findAgent(limited.id) == readOnly)
        check(prefs.saveAgent(limited.id, AgentRecord.build(AgentMode.CAREFUL)))
        store.deleteConnection(limited.id)
        val replaced = connection.copy(id = "boundary-replaced", grant = "synthetic-grant-replaced")
        store.putConnection(replaced)
        prefs.saveAgent(replaced.id, AgentRecord.build(AgentMode.TRUSTED))
        AbilityId.entries.forEach { ability ->
            val startsOn = ability != AbilityId.AGENT_NOTIFICATIONS && ability != AbilityId.CAMERA
            check(prefs.isAgentAbilityOn(replaced.id, ability) == startsOn)
            prefs.setAgentAbility(replaced.id, ability, true)
            check(prefs.isAgentAbilityOn(replaced.id, ability))
            prefs.setAgentAbility(replaced.id, ability, false)
            check(!prefs.isAgentAbilityOn(replaced.id, ability))
        }
        prefs.setAgentAbility(connection.id, AbilityId.LOCATION, false)
        store.deleteConnection(replaced.id)
        check(AbilityId.entries.all { db.find(StoredKey.AgentAbility(replaced.id, it)) == null })
        check(!prefs.isAgentAbilityOn(connection.id, AbilityId.LOCATION))
        check(prefs.findAgent(replaced.id) == null)
        check(!prefs.saveAgent(replaced.id, AgentRecord.build(AgentMode.TRUSTED)))
        check(prefs.findAgent(replaced.id) == null)
        check(store.connections() == listOf(connection))
        val database = db.writableDatabase
        database.execSQL("CREATE TEMP TRIGGER reject_use_insert BEFORE INSERT ON connections BEGIN SELECT RAISE(ABORT, 'Call use must update the existing row'); END")
        try {
            store.markSignedIn(connection.id, 3)
            store.markSignedIn(connection.id, 4)
            store.markSignedIn(replaced.id, 10)
            store.touchConnection(connection.id, 5)
            store.touchConnection(connection.id, 4)
            store.touchConnection(replaced.id, 10)
            check(store.connection(connection.id) == connection.copy(signedInAt = 3, lastUsedAt = 5))
            check(store.connection(replaced.id) == null)
        } finally {
            database.execSQL("DROP TRIGGER reject_use_insert")
        }
        val storedClient = db.readableDatabase.rawQuery("SELECT json FROM clients", null).use { it.moveToFirst(); it.getString(0) }
        store.client(client.clientId)
        check(db.readableDatabase.rawQuery("SELECT json FROM clients", null).use { it.moveToFirst(); it.getString(0) } == storedClient)
        val audit = SqlAuditStore(db)
        val entry = AuditEntry(1, -1, "actor", "unknown", "detail", "outcome", "previous", "hash")
        audit.append(entry)
        check(audit.last() == entry)
        check(audit.recent(10, null) == listOf(entry))
        val entries = mutableListOf<AuditEntry>()
        audit.forEachInOrder(entries::add)
        check(entries == listOf(entry))
        val links = Links(db, BrokerApp.of(context).ids)
        for ((flag, assignment) in listOf(-1 to null, 0 to "", 1 to "assignment-1", 2 to "assignment-2")) {
            val tokenId = "boundary-link-$flag"
            db.writableDatabase.insertOrThrow("links", null, ContentValues().apply {
                put("token", tokenId); put("kind", "future"); put("path", "arbitrary-path")
                put("sandbox_assignment", assignment); put("expires", Long.MAX_VALUE); put("once", flag); put("used", flag)
                put("max_bytes", -1); put("connection_id", connection.id); put("created", -1)
            })
            val expected = Links.Link(tokenId, LinkKind.Unknown("future"), "arbitrary-path", assignment, Long.MAX_VALUE, flag == 1, flag == 1, -1, connection.id, -1)
            check(links.find(tokenId) == expected)
            check(links.find(tokenId) == expected)
            check(db.readableDatabase.rawQuery("SELECT sandbox_assignment FROM links WHERE token = ?", arrayOf(tokenId)).use { it.moveToFirst(); if (it.isNull(0)) null else it.getString(0) } == assignment)
        }
        val deny = DenyList(db)
        db.save(Fixed.DENY_LIST, "[\"boundary.package\",\"boundary.package\",null,true,123]")
        check(deny.listHandHidden() == setOf("boundary.package", "null", "true", "123"))
        check(db.find(Fixed.DENY_LIST) == "[\"boundary.package\",\"boundary.package\",null,true,123]")
        deny.hide("example.hidden")
        check(deny.isDenied("example.hidden"))
        deny.show("example.hidden")
        check(!deny.isDenied("example.hidden"))
    }

    private fun verifyWideAccessRows(db: Db, store: SqlOAuthStore, template: Connection) {
        var now = 1_000L
        val prefs = Prefs(db, { now }) { Features(Feature.entries.toSet()) }
        val held = template.copy(id = "boundary-wide", grant = "synthetic-grant-wide")
        store.putConnection(held)
        check(prefs.saveAgent(held.id, AgentRecord.build(AgentMode.TRUSTED)))
        check(prefs.findWideAccess(held.id) == null)
        check(prefs.saveAgent(held.id, AgentRecord.build(AgentMode.FULL_ACCESS)))
        val started = WideAccess.buildStarted(1_000L)
        check(prefs.findWideAccess(held.id) == started)
        now = 2_000L
        check(prefs.saveAgent(held.id, AgentRecord.build(AgentMode.FULL_ACCESS)))
        check(prefs.findWideAccess(held.id) == started) { "Saving the same mode restarted the check-in" }
        check(!prefs.saveWideAccessIfUnchanged(held.id, null, started.toCheckedIn(now)))
        check(prefs.saveWideAccessIfUnchanged(held.id, started, started.toCheckedIn(now)))
        check(prefs.saveAgent(held.id, AgentRecord.build(AgentMode.AUTOPILOT)))
        check(prefs.findWideAccess(held.id) == WideAccess.buildStarted(2_000L))
        check(prefs.saveAgent(held.id, AgentRecord.build(AgentMode.CAREFUL)))
        check(prefs.findWideAccess(held.id) == null)
        check(prefs.saveAgent(held.id, AgentRecord.build(AgentMode.FULL_ACCESS)))
        store.deleteConnection(held.id)
        check(prefs.findWideAccess(held.id) == null)
        check(!prefs.saveWideAccessIfUnchanged(held.id, null, started))
    }

    private fun verifySignedInRows(store: SqlOAuthStore) {
        val id = "boundary-signed-in"
        check(!store.hasCodeOrUnusedRefreshToken(id, 0))
        val code = AuthCode("signed-in-code", id, "boundary-client", "https://example.test/callback", "synthetic-challenge", null, 10)
        store.putCode(code)
        check(store.hasCodeOrUnusedRefreshToken(id, 10))
        check(!store.hasCodeOrUnusedRefreshToken(id, 11))
        check(store.takeCode(code.codeHash) == code)
        val refresh = TokenRecord("signed-in-refresh", TokenRecord.Kind.REFRESH, id, "arbitrary-resource", 20)
        store.putToken(TokenRecord("signed-in-access", TokenRecord.Kind.ACCESS, id, "arbitrary-resource", 20))
        check(!store.hasCodeOrUnusedRefreshToken(id, 5))
        store.putToken(refresh)
        check(store.hasCodeOrUnusedRefreshToken(id, 20))
        check(!store.hasCodeOrUnusedRefreshToken(id, 21))
        store.markRefreshUsed(refresh.tokenHash, RefreshReplay("signed-in-access-hash", "signed-in-refresh-hash", "signed-in-sealed-reply"))
        check(!store.hasCodeOrUnusedRefreshToken(id, 5))
    }

    private fun listTableNames(db: Db): Set<String> = listSchemaNames(db, "table")

    private fun listIndexNames(db: Db): Set<String> = listSchemaNames(db, "index")

    private fun listSchemaNames(db: Db, type: String): Set<String> =
        db.readableDatabase.rawQuery("SELECT name FROM sqlite_master WHERE type = ? AND name NOT LIKE 'sqlite_%' AND name NOT LIKE 'android_%'", arrayOf(type)).use { c ->
            buildSet { while (c.moveToNext()) add(c.getString(0)) }
        }

    internal fun buildSandboxes(db: Db) = SandboxAssignments(
        listCodeByConnection = { emptyMap() },
        store = SandboxAssignmentStore(db),
        listInstalled = { emptyMap() },
        newId = { error("This check assigns no sandbox") },
        requestStop = { _, _ -> },
        recordEvent = {},
    )
}
