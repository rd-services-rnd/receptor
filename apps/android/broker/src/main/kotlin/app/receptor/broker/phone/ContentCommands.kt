package app.receptor.broker.phone

import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import android.content.ContentResolver
import app.receptor.broker.BrokerApp
import app.receptor.broker.risk.markSessionUntrustedAndWarn
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.Exit
import receptor.core.cli.ArgumentParser
import receptor.core.cli.ContentQueryInput
import receptor.core.cli.ContentSource
import receptor.core.cli.Call
import receptor.core.cli.Command
import receptor.core.cli.CommandFailure
import receptor.core.cli.Description
import receptor.core.cli.Opt
import receptor.core.cli.Tier
import receptor.core.cli.UsageException
import receptor.core.features.Feature
import receptor.core.features.Features
import receptor.core.modules.texts.TextsLimits
import receptor.core.policy.Redact

internal fun buildContentQuery(input: ContentQueryInput, limit: Int) = Bundle().apply {
    input.selection?.let { putString(ContentResolver.QUERY_ARG_SQL_SELECTION, it) }
    input.selectionArgs.takeIf { it.isNotEmpty() }?.let { putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, it.toTypedArray()) }
    input.sortOrder?.let { putString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER, it) }
    putInt(ContentResolver.QUERY_ARG_LIMIT, limit)
}

class ContentQuery internal constructor(
    private val getFeatures: () -> Features,
    private val requireTextsAccess: () -> Unit,
    private val readTexts: suspend (ContentQueryInput, Int) -> TextRows,
    private val readProvider: (ContentQueryInput, Int) -> List<JsonObject>,
    private val markUntrusted: suspend (Call, String) -> Unit,
    private val isDenied: (String?) -> Boolean,
) : Command() {
    constructor(app: BrokerApp) : this(
        { app.features }, { app.texts.requireReadAccess(app.prefs.ownerName) },
        { input, limit -> TextsContent.query(app.moduleClient, input, limit) },
        { input, limit -> readAndroidProvider(app, input, limit) },
        { call, what -> markSessionUntrustedAndWarn(app, call, what) }, { app.denyList.isDenied(it) },
    )

    override val arguments = ArgumentParser(ContentQueryInput::parse)
    override val name = "content query"
    override val usage = "<uri>"
    override val summary = "Query a content provider that has no command of its own, such as texts"
    override val tier = Tier.READ
    override val listing = true
    override val options = listOf(
        Opt("projection", "a,b", "columns to return (default: all)"),
        Opt("where", "SQL", "selection, e.g. \"date > ?\""),
        Opt("arg", "VALUE", "a selection argument (repeat for each ?)"),
        Opt("sort", "SQL", "sort order, e.g. \"date DESC\""),
    )
    override val details = """
        Default limit is 100 rows. Big results go to a file. 'receptor content uris' lists useful URIs.
        One-time codes in messages are always hidden. Text queries return at most 100 rows. Their --where and
        --sort can use columns such as address, date, read, type and thread_id, but not a message's words.
    """.trimIndent()

    override fun describe(call: Call): Description? {
        val input = call.arguments(arguments)
        val done = when (input.source) {
            ContentSource.MESSAGES -> "Read text messages"
            ContentSource.CONTACTS, ContentSource.CALENDAR, ContentSource.MEDIA, ContentSource.OTHER -> return null
        }
        return Description(done, done = done)
    }

    override suspend fun run(call: Call): Int {
        val input = call.arguments(arguments)
        input.source.feature?.takeUnless(getFeatures()::has)?.let { throw CommandFailure(Exit.UNAVAILABLE, "this version of Receptor doesn't read ${it.what}") }
        input.source.ownCommands?.let { throw UsageException("content query doesn't read this. Use $it.") }
        val limit = { (call.limit ?: 100).coerceIn(1, 100_000) }
        val texts = if (input.source == ContentSource.MESSAGES) {
            requireTextsAccess()
            readTexts(input, limit())
        } else null
        val rows = texts?.rows ?: readProvider(input, limit())
        if (input.isUntrusted) markUntrusted(call, if (texts == null) "that provider" else "text messages")
        call.emitList(rows.filterNot { isDenied((it["package_name"] as? JsonPrimitive)?.content) })
        if (texts != null) noteTextCuts(call, texts)
        return Exit.OK
    }

    private suspend fun noteTextCuts(call: Call, texts: TextRows) {
        if ((call.limit ?: 0) > TextsLimits.QUERY_MAX_ROWS) {
            call.err("Note: text queries return at most ${TextsLimits.QUERY_MAX_ROWS} rows.")
        }
        if (texts.hasRowsLeftOut) {
            call.err("Note: some rows were left out because the result was too big. " +
                "Ask for fewer columns with --projection, or narrow --where.")
        }
    }
}

private fun readAndroidProvider(app: BrokerApp, input: ContentQueryInput, limit: Int): List<JsonObject> {
    val uri = Uri.parse(input.uri.getOrThrow())
    val query = buildContentQuery(input, limit)
    val projection = when (val columns = input.projection) {
        ContentQueryInput.Projection.All -> null
        is ContentQueryInput.Projection.Columns -> columns.names.toTypedArray()
    }
    return try {
        app.contentResolver.query(uri, projection, query, null)?.use { read(it, limit) }
    } catch (e: SecurityException) {
        throw CommandFailure(Exit.DENIED, "not allowed: ${e.message}")
    } catch (e: IllegalArgumentException) {
        throw CommandFailure(Exit.USAGE, e.message ?: "bad query")
    } ?: throw CommandFailure(Exit.UNAVAILABLE, "no provider answers $uri")
}

private fun read(c: Cursor, limit: Int): List<JsonObject> = buildList {
    while (c.moveToNext() && size < limit) {
        add(buildJsonObject {
            for (i in 0 until c.columnCount) {
                val name = c.getColumnName(i)
                when (c.getType(i)) {
                    Cursor.FIELD_TYPE_NULL -> {}
                    Cursor.FIELD_TYPE_INTEGER -> put(name, c.getLong(i))
                    Cursor.FIELD_TYPE_FLOAT -> put(name, c.getDouble(i))
                    Cursor.FIELD_TYPE_BLOB -> put(name, "<${c.getBlob(i).size} bytes>")
                    else -> put(name, Redact.codes(c.getString(i)))
                }
            }
        })
    }
}

class ContentUris(private val getFeatures: () -> Features) : Command() {
    override val name = "content uris"
    override val summary = "Useful content URIs and the columns worth asking for"
    override val tier = Tier.METADATA

    override suspend fun run(call: Call): Int {
        val uris = if (getFeatures().has(Feature.TEXT_MESSAGES)) TEXT_URIS else emptyMap()
        call.emitList(uris.map { (uri, about) -> buildJsonObject { put("uri", uri); put("about", about) } })
        return Exit.OK
    }

    private companion object {
        val TEXT_URIS = mapOf(
            "content://sms/inbox" to "received texts: address, body (one-time codes hidden), date (ms), read",
            "content://sms/sent" to "sent texts",
        )
    }
}
