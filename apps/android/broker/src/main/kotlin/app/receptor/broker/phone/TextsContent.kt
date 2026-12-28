package app.receptor.broker.phone

import android.provider.Telephony.Sms
import app.receptor.broker.BrokerLog
import app.receptor.broker.modules.ModuleClient
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.Exit
import receptor.core.catchAndRecordFailure
import receptor.core.catchAndRecordFailureRethrowingCancellation
import receptor.core.cli.CommandFailure
import receptor.core.cli.ContentQueryInput
import receptor.core.modules.texts.TextsCall
import receptor.core.modules.texts.TextsColumns
import receptor.core.modules.texts.TextsLimits
import receptor.core.modules.texts.TextsRefusal
import receptor.core.modules.texts.TextsRequest
import receptor.core.modules.texts.TextsSelection
import receptor.core.policy.Redact

internal class TextRows(val rows: List<JsonObject>, val hasRowsLeftOut: Boolean)

internal object TextsContent {
    suspend fun query(
        client: ModuleClient,
        input: ContentQueryInput,
        limit: Int,
        recordFailure: (String) -> Unit = BrokerLog::recordFailure,
    ): TextRows {
        requireQueryAvoidsHiddenCodes(input)
        val request = recordFailure.catchAndRecordFailure("Invalid text content query") {
            val uri = input.uri.getOrThrow()
            val projection = when (val columns = input.projection) {
                ContentQueryInput.Projection.All -> TextsColumns.toDefaultProjection(uri)
                is ContentQueryInput.Projection.Columns -> columns.names
            }
            TextsRequest.Query(uri, projection, input.selection, input.selectionArgs,
                limit.coerceIn(1, TextsLimits.QUERY_MAX_ROWS), input.sortOrder)
        }.getOrNull() ?: throw TextsRefusal.INVALID.toFailure()
        val rows = client.call(TextsCall.QUERY, request).value.rows
        val isShort = rows.size < request.limit
        val hasRowsLeftOut = isShort && (findMatchCount(client, request, recordFailure) ?: 0) > rows.size
        return TextRows(rows.map(::toRecord), hasRowsLeftOut)
    }

    private fun requireQueryAvoidsHiddenCodes(input: ContentQueryInput) {
        val filtersOnWords = input.selection?.let(TextsSelection::avoidsMessageText) == false
        val ordersByWords = input.sortOrder?.let(TextsSelection::ordersByMessageText) == true
        if (Redact.showCodes() || !filtersOnWords && !ordersByWords) return
        throw CommandFailure(Exit.USAGE, "--where and --sort on text messages can use columns such as address, date, read, type and thread_id, but not the words of a message. " +
            "Read the messages and look through them yourself.")
    }

    private suspend fun findMatchCount(
        client: ModuleClient,
        request: TextsRequest.Query,
        recordFailure: (String) -> Unit,
    ): Int? = recordFailure.catchAndRecordFailureRethrowingCancellation("Text row count unavailable") {
        val ids = TextsRequest.Query(request.uri, listOf(Sms._ID), request.selection, request.selectionArgs, request.limit)
        client.call(TextsCall.QUERY, ids).value.rows.size
    }.getOrNull()

    private fun toRecord(row: Map<String, String?>): JsonObject = buildJsonObject {
        for ((column, cell) in row) {
            if (cell == null) continue
            val number = cell.toLongOrNull()?.takeIf { TextsColumns.isNumeric(column) }
            if (number != null) put(column, number) else put(column, Redact.codes(cell))
        }
    }
}
