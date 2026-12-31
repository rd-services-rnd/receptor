package app.receptor.broker.storage

import app.receptor.broker.BrokerLog
import app.receptor.broker.abilities.deletePermissionRequests
import app.receptor.broker.shared.removeFromSharedFiles
import app.receptor.broker.sandbox.SandboxAssignments
import receptor.core.prefs.StoredKey
import android.content.ContentValues
import receptor.core.abilities.AbilityId
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import app.receptor.broker.upgrade.BrokerUpgradePlan
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.serialization.KSerializer
import receptor.core.ReceptorJson
import receptor.core.Clock
import receptor.core.audit.AuditLog
import app.receptor.broker.activity.items.deleteActivityReferences
import app.receptor.broker.remote.endFileLinks
import receptor.core.audit.ActivityCursor
import receptor.core.audit.AuditEntry
import receptor.core.audit.AuditStore
import receptor.core.auth.AuthCode
import receptor.core.auth.Connection
import receptor.core.auth.OAuthClient
import receptor.core.auth.OAuthStore
import receptor.core.auth.RefreshReplay
import receptor.core.auth.TokenRecord
import receptor.core.cli.CommandFailure
import receptor.core.Exit

class Db(context: Context, internal val clock: Clock = Clock(System::currentTimeMillis)) : SQLiteOpenHelper(context, "broker.db", null, BrokerSchema.VERSION), AuditedWrites.Transactions {

    val audit = AuditLog(SqlAuditStore(this), clock)
    val auditedWrites = AuditedWrites(audit, this)

    override fun onCreate(db: SQLiteDatabase) = BrokerSchema.STATEMENTS.forEach(db::execSQL)

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = upgrade(db, oldVersion, newVersion)

    override fun onDowngrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = upgrade(db, oldVersion, newVersion)

    private fun upgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        when (val plan = BrokerUpgradePlan.build(oldVersion, newVersion)) {
            is BrokerUpgradePlan.Run -> plan.steps.forEach { step ->
                step.runOn(db)
                BrokerLog.recordEvent("Upgraded broker database step=${step.name} to=${step.toVersion}")
            }
            is BrokerUpgradePlan.Refuse -> {
                BrokerLog.recordFailure("${plan.refusal.message} from=$oldVersion to=$newVersion")
                throw SQLiteException(plan.refusal.message)
            }
        }
    }

    fun find(key: StoredKey): String? = readableDatabase.findStored(key)

    fun listByFamily(family: StoredKey.Family): Map<String, String> {
        val prefix = family.prefix
        return readableDatabase.rawQuery(
            "SELECT k, v FROM kv WHERE substr(k, 1, ?) = ?",
            arrayOf(prefix.length.toString(), prefix),
        ).use { c ->
            buildMap {
                while (c.moveToNext()) put(c.getString(0).removePrefix(prefix), c.getString(1))
            }
        }
    }

    fun <T : Any> writeForConnection(connectionId: String, write: () -> T): T =
        writeIfConnectionExists(connectionId, write)
            ?: throw CommandFailure(Exit.DENIED, "This connection was disconnected on the phone.")

    fun <T : Any> writeIfConnectionExists(connectionId: String, write: () -> T): T? = transaction {
        val exists = writableDatabase.rawQuery("SELECT 1 FROM connections WHERE id = ?", arrayOf(connectionId)).use { it.moveToFirst() }
        if (exists) write() else null
    }

    override fun <T> transaction(write: () -> T): T {
        val db = writableDatabase
        db.beginTransaction()
        try {
            return write().also { db.setTransactionSuccessful() }
        } finally {
            db.endTransaction()
        }
    }

    fun delete(key: StoredKey) = writableDatabase.deleteStored(key)

    fun save(key: StoredKey, value: String) = writableDatabase.saveStored(key, value)
}

internal fun SQLiteDatabase.findStored(key: StoredKey): String? =
    rawQuery("SELECT v FROM kv WHERE k = ?", arrayOf(key.value)).use { if (it.moveToFirst()) it.getString(0) else null }

internal fun SQLiteDatabase.saveStored(key: StoredKey, value: String) {
    insertWithOnConflict("kv", null, ContentValues().apply { put("k", key.value); put("v", value) }, SQLiteDatabase.CONFLICT_REPLACE)
}

internal fun SQLiteDatabase.deleteStored(key: StoredKey) {
    delete("kv", "k = ?", arrayOf(key.value))
}

private fun <T> Db.one(sql: String, args: Array<String>, serializer: KSerializer<T>): T? =
    readableDatabase.rawQuery(sql, args).use { c ->
        if (c.moveToFirst()) ReceptorJson.decodeFromString(serializer, c.getString(0)) else null
    }

internal fun Db.findConnection(id: String) = one("SELECT json FROM connections WHERE id = ?", arrayOf(id), Connection.serializer())

class SqlOAuthStore(
    private val db: Db,
    private val sandboxes: SandboxAssignments,
    private val onConnectionDeleted: (String, Connection?) -> Unit = { _, _ -> },
) : OAuthStore {
    private val w get() = db.writableDatabase

    private fun <T> json(serializer: KSerializer<T>, value: T) = ReceptorJson.encodeToString(serializer, value)

    override fun putClient(client: OAuthClient) {
        w.insertWithOnConflict("clients", null, ContentValues().apply {
            put("client_id", client.clientId); put("json", json(OAuthClient.serializer(), client))
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    override fun client(clientId: String) = db.one("SELECT json FROM clients WHERE client_id = ?", arrayOf(clientId), OAuthClient.serializer())

    override fun clientCount(): Int = db.readableDatabase.rawQuery("SELECT COUNT(*) FROM clients", null).use { it.moveToFirst(); it.getInt(0) }

    override fun clients(): List<OAuthClient> = db.readableDatabase.rawQuery("SELECT json FROM clients", null).use { c ->
        buildList { while (c.moveToNext()) add(ReceptorJson.decodeFromString(OAuthClient.serializer(), c.getString(0))) }
    }

    override fun deleteClient(clientId: String) {
        w.delete("clients", "client_id = ?", arrayOf(clientId))
    }

    override fun putConnection(connection: Connection) {
        w.insertWithOnConflict("connections", null, ContentValues().apply {
            put("id", connection.id); put("grant_token", connection.grant); put("json", json(Connection.serializer(), connection))
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    override fun createSignIn(connection: Connection, code: AuthCode, saveOwnerChoices: (Connection) -> Unit) {
        db.transaction { super.createSignIn(connection, code, saveOwnerChoices) }
    }

    override fun activateReplacement(connection: Connection, issue: () -> receptor.core.auth.AuthReply) =
        db.auditedWrites.transaction { super.activateReplacement(connection, issue) }

    override fun replaceSignIn(connection: Connection, code: AuthCode) {
        db.auditedWrites.transaction { super.replaceSignIn(connection, code) }
    }

    override fun connection(id: String) = db.findConnection(id)

    override fun connectionByGrant(grant: String) =
        db.one("SELECT json FROM connections WHERE grant_token = ?", arrayOf(grant), Connection.serializer())

    override fun connections(): List<Connection> = db.readableDatabase.rawQuery("SELECT json FROM connections", null).use { c ->
        buildList { while (c.moveToNext()) add(ReceptorJson.decodeFromString(Connection.serializer(), c.getString(0))) }
    }

    override fun touchConnection(id: String, at: Long) = change(id) { if (at > it.lastUsedAt) it.copy(lastUsedAt = at) else it }

    override fun markSignedIn(id: String, at: Long) = change(id) { if (it.signedInAt == null) it.copy(signedInAt = at) else it }

    override fun markCollected(id: String, at: Long) = change(id) { if (it.collectedAt == null) it.copy(collectedAt = at) else it }

    private fun change(id: String, toChanged: (Connection) -> Connection) {
        db.transaction {
            val connection = connection(id) ?: return@transaction
            val changed = toChanged(connection)
            if (changed == connection) return@transaction
            w.update("connections", ContentValues().apply { put("json", json(Connection.serializer(), changed)) }, "id = ?", arrayOf(id))
        }
    }

    override fun deleteConnection(id: String) {
        val deleted = connection(id)
        sandboxes.retireAllThen(id) {
            deleteCodesAndTokens(id)
            w.delete("connections", "id = ?", arrayOf(id))
            w.delete("triggers", "connection_id = ?", arrayOf(id))
            w.delete("geofences", "connection_id = ?", arrayOf(id))
            db.delete(StoredKey.Family.TRACK_EVERY_MS.toKey(id))
            db.delete(StoredKey.Family.AGENT.toKey(id))
            db.delete(StoredKey.Family.WIDE_ACCESS.toKey(id))
            AbilityId.entries.forEach { db.delete(StoredKey.AgentAbility(id, it)) }
            db.delete(StoredKey.Family.AGENT_PAUSED.toKey(id))
            db.delete(StoredKey.Family.SANDBOX_LIMIT.toKey(id))
            db.removeFromSharedFiles(id)
            db.deletePermissionRequests(id)
            db.deleteActivityReferences(id)
        }
        onConnectionDeleted(id, deleted)
    }

    override fun deleteCodesAndTokens(connectionId: String) {
        db.auditedWrites.transaction {
            w.delete("codes", "connection_id = ?", arrayOf(connectionId))
            w.delete("tokens", "connection_id = ?", arrayOf(connectionId))
            db.endFileLinks(connectionId)
        }
    }

    override fun putCode(code: AuthCode) {
        w.insertWithOnConflict("codes", null, ContentValues().apply {
            put("hash", code.codeHash); put("connection_id", code.connectionId); put("expires", code.expiresAt)
            put("json", json(AuthCode.serializer(), code))
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    @Synchronized
    override fun takeCode(codeHash: String): AuthCode? {
        val code = db.one("SELECT json FROM codes WHERE hash = ?", arrayOf(codeHash), AuthCode.serializer()) ?: return null
        w.delete("codes", "hash = ?", arrayOf(codeHash))
        return code
    }

    override fun putToken(token: TokenRecord) {
        w.insertWithOnConflict("tokens", null, ContentValues().apply {
            put("hash", token.tokenHash); put("connection_id", token.connectionId); put("expires", token.expiresAt)
            put("json", json(TokenRecord.serializer(), token))
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    override fun token(tokenHash: String) = db.one("SELECT json FROM tokens WHERE hash = ?", arrayOf(tokenHash), TokenRecord.serializer())

    @Synchronized
    override fun markRefreshUsed(tokenHash: String, replay: RefreshReplay) {
        token(tokenHash)?.let { putToken(it.copy(kind = TokenRecord.Kind.USED_REFRESH, replay = replay)) }
    }

    override fun hasCodeOrUnusedRefreshToken(connectionId: String, now: Long): Boolean {
        val args = arrayOf(connectionId, now.toString())
        val hasCode = db.readableDatabase.rawQuery("SELECT 1 FROM codes WHERE connection_id = ? AND expires >= ? LIMIT 1", args).use { it.moveToFirst() }
        return hasCode || listUnusedRefreshTokens(connectionId, now).isNotEmpty()
    }

    override fun findUnusedRefreshTokenExpiresAt(connectionId: String, now: Long): Long? =
        listUnusedRefreshTokens(connectionId, now).maxOfOrNull { it.expiresAt }

    private fun listUnusedRefreshTokens(connectionId: String, now: Long): List<TokenRecord> =
        db.readableDatabase.rawQuery("SELECT json FROM tokens WHERE connection_id = ? AND expires >= ?", arrayOf(connectionId, now.toString())).use { c ->
            buildList { while (c.moveToNext()) add(ReceptorJson.decodeFromString(TokenRecord.serializer(), c.getString(0))) }
        }.filter { it.kind == TokenRecord.Kind.REFRESH }

    override fun deleteExpiredBefore(cutoff: Long) {
        w.delete("codes", "expires < ?", arrayOf(cutoff.toString()))
        w.delete("tokens", "expires < ?", arrayOf(cutoff.toString()))
    }
}

class SqlAuditStore(private val db: Db) : AuditStore {
    fun firstRecordedAtMsOrZero(): Long =
        db.readableDatabase.rawQuery("SELECT MIN(ts) FROM audit", null).use { if (it.moveToFirst()) it.getLong(0) else 0L }

    private fun read(c: android.database.Cursor) = AuditEntry(
        seq = c.getLong(0), ts = c.getLong(1), actor = c.getString(2), action = c.getString(3),
        detail = c.getString(4), outcome = c.getString(5), prev = c.getString(6), hash = c.getString(7),
    )

    private val cols = "seq, ts, actor, action, detail, outcome, prev, hash"

    override fun last(): AuditEntry? =
        db.readableDatabase.rawQuery("SELECT $cols FROM audit ORDER BY seq DESC LIMIT 1", null).use { if (it.moveToFirst()) read(it) else null }

    override fun append(entry: AuditEntry) {
        db.writableDatabase.insertOrThrow("audit", null, ContentValues().apply {
            put("seq", entry.seq); put("ts", entry.ts); put("actor", entry.actor); put("action", entry.action)
            put("detail", entry.detail); put("outcome", entry.outcome); put("prev", entry.prev); put("hash", entry.hash)
        })
    }

    override fun recent(limit: Int, actor: String?): List<AuditEntry> {
        val (where, args) = if (actor == null) "" to emptyArray() else "WHERE actor = ?" to arrayOf(actor)
        return db.readableDatabase.rawQuery("SELECT $cols FROM audit $where ORDER BY seq DESC LIMIT $limit", args).use { c ->
            buildList { while (c.moveToNext()) add(read(c)) }
        }
    }

    override fun forEachInOrder(block: (AuditEntry) -> Unit) {
        db.readableDatabase.rawQuery("SELECT $cols FROM audit ORDER BY seq", null).use { c ->
            while (c.moveToNext()) block(read(c))
        }
    }

    override fun first(): AuditEntry? =
        db.readableDatabase.rawQuery("SELECT $cols FROM audit ORDER BY seq LIMIT 1", null).use { if (it.moveToFirst()) read(it) else null }

    override fun listNewestBefore(cursor: ActivityCursor, limit: Int): List<AuditEntry> {
        val (where, args) = when (cursor) {
            ActivityCursor.Newest -> "" to emptyArray()
            is ActivityCursor.Before -> "WHERE seq < ?" to arrayOf(cursor.seq.toString())
        }
        return db.readableDatabase.rawQuery("SELECT $cols FROM audit $where ORDER BY seq DESC LIMIT $limit", args).use { c ->
            buildList { while (c.moveToNext()) add(read(c)) }
        }
    }

    override fun listWithActions(actions: Set<String>): List<AuditEntry> {
        if (actions.isEmpty()) return emptyList()
        val marks = actions.joinToString(", ") { "?" }
        return db.readableDatabase.rawQuery("SELECT $cols FROM audit WHERE action IN ($marks) ORDER BY seq", actions.toTypedArray()).use { c ->
            buildList { while (c.moveToNext()) add(read(c)) }
        }
    }

    override fun listWithActionsSince(actions: Set<String>, sinceMs: Long): List<AuditEntry> {
        if (actions.isEmpty()) return emptyList()
        val marks = actions.joinToString(", ") { "?" }
        val args = (actions.toList() + sinceMs.toString()).toTypedArray()
        return db.readableDatabase.rawQuery("SELECT $cols FROM audit WHERE action IN ($marks) AND ts >= ? ORDER BY seq", args).use { c ->
            buildList { while (c.moveToNext()) add(read(c)) }
        }
    }
}
