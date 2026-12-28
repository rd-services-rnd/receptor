package app.receptor.module.sms

import android.content.ContentResolver
import android.content.Context
import android.database.sqlite.SQLiteException
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import receptor.core.modules.texts.TextsRefusal
import receptor.core.modules.texts.TextsReply
import receptor.core.modules.texts.TextsRequest

internal class SmsQuery(private val context: Context) {
    private val handler = Handler(Looper.getMainLooper())

    fun read(request: TextsRequest.Query, deadlineMs: Long): TextsReply.Rows {
        val signal = CancellationSignal()
        val cancel = Runnable(signal::cancel)
        handler.postAtTime(cancel, deadlineMs)
        try {
            signal.throwIfCanceled()
            val selection = SmsSelection.parse(request.selection, request.selectionArgs.size)
            val uri = Uri.parse(request.uri)
            val queryArgs = Bundle().apply {
                putString(ContentResolver.QUERY_ARG_SQL_SELECTION, selection)
                putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, request.selectionArgs.toTypedArray())
                putInt(ContentResolver.QUERY_ARG_LIMIT, request.limit)
                request.sortOrder?.let { putString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER, it) }
            }
            val cursor = context.contentResolver.query(uri, request.projection.toTypedArray(), queryArgs, signal)
                ?: throw TextsCallFailure(TextsRefusal.INVALID)
            return cursor.use {
                val columns = request.projection.associateWith(cursor::getColumnIndexOrThrow)
                QueryRows.read(request) {
                    signal.throwIfCanceled()
                    if (cursor.moveToNext()) columns.mapValues { (_, index) -> cursor.getString(index) } else null
                }
            }.also {
                if (SystemClock.uptimeMillis() >= deadlineMs) throw TextsCallFailure(TextsRefusal.TIMEOUT)
            }
        } catch (error: SQLiteException) {
            if (isUnsupportedQuery(error)) throw TextsCallFailure(TextsRefusal.INVALID, error)
            throw error
        } finally {
            handler.removeCallbacks(cancel)
        }
    }

    private fun isUnsupportedQuery(error: SQLiteException): Boolean =
        error.javaClass == SQLiteException::class.java && invalidQuery.any { it in error.message.orEmpty() }

    companion object {
        private val invalidQuery = listOf("no such column", "syntax error", "incomplete input", "ambiguous column", "no such function")
    }
}
