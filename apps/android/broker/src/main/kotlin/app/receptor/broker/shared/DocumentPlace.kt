package app.receptor.broker.shared

import android.content.ContentResolver
import android.database.Cursor
import android.net.Uri
import android.os.CancellationSignal
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import app.receptor.broker.BrokerLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import receptor.core.shared.FileFacts
import receptor.core.shared.FilePlace
import receptor.core.shared.FileReachText
import receptor.core.shared.SharedItem
import java.io.InputStream
import kotlin.coroutines.resume

internal class DocumentPlace(private val resolver: ContentResolver, private val item: SharedItem) : FilePlace {
    internal class Found(val uri: Uri, val documentId: String?, val facts: FileFacts)

    private val root: Uri = Uri.parse(item.uri)

    override suspend fun find(parts: List<String>): FileFacts? = findDocument(parts)?.facts

    override suspend fun list(parts: List<String>): List<FileFacts> = listChildren(getDocument(parts), parts).map { it.facts }

    override suspend fun <T> read(parts: List<String>, use: suspend (InputStream) -> T): T {
        val document = getDocument(parts)
        val stream = openInTime(parts) { signal -> resolver.openAssetFileDescriptor(document.uri, READ_ONLY, signal)?.createInputStream() }
            ?: throw FileReachText.buildMissing(buildPath(parts))
        return stream.use { use(it) }
    }

    private suspend fun getDocument(parts: List<String>): Found = findDocument(parts) ?: throw FileReachText.buildMissing(buildPath(parts))

    internal suspend fun findDocument(parts: List<String>): Found? {
        var current = findRoot() ?: return null
        parts.forEachIndexed { depth, name ->
            if (!current.facts.isFolder) return null
            current = listChildren(current, parts.take(depth)).firstOrNull { it.facts.name == name } ?: return null
        }
        return current
    }

    private suspend fun findRoot(): Found? {
        val id = if (item.isFolder) DocumentsContract.getTreeDocumentId(root) else null
        val uri = if (id == null) root else DocumentsContract.buildDocumentUriUsingTree(root, id)
        return queryInTime(uri, emptyList()).firstOrNull()?.let { Found(uri, id, it.facts.copy(isFolder = item.isFolder)) }
    }

    private suspend fun listChildren(folder: Found, parts: List<String>): List<Found> {
        val id = folder.documentId ?: return emptyList()
        return queryInTime(DocumentsContract.buildChildDocumentsUriUsingTree(root, id), parts).filter { it.facts.name.isNotEmpty() && '/' !in it.facts.name }
    }

    private suspend fun queryInTime(uri: Uri, parts: List<String>): List<Found> = openInTime(parts) { signal ->
        resolver.query(uri, DOCUMENT_COLUMNS, null, null, null, signal)?.use { rows -> buildList { while (rows.moveToNext()) add(readRow(rows, uri)) } }
    }.orEmpty()

    private fun readRow(rows: Cursor, queried: Uri): Found {
        val id = rows.findString(Document.COLUMN_DOCUMENT_ID)
        val uri = if (item.isFolder && id != null) DocumentsContract.buildDocumentUriUsingTree(root, id) else queried
        val facts = FileFacts(
            name = rows.findString(Document.COLUMN_DISPLAY_NAME).orEmpty(),
            isFolder = rows.findString(Document.COLUMN_MIME_TYPE) == Document.MIME_TYPE_DIR,
            sizeBytes = rows.findNumber(Document.COLUMN_SIZE),
            modifiedMs = rows.findNumber(Document.COLUMN_LAST_MODIFIED),
        )
        return Found(uri, id, facts)
    }

    private suspend fun <T> openInTime(parts: List<String>, open: (CancellationSignal) -> T?): T? {
        val opened = openDocumentInTime(open = open) ?: throw FileReachText.buildSlow(buildPath(parts))
        return opened.getOrNull()
    }

    private fun buildPath(parts: List<String>): String = (listOf(item.agentPath) + parts).joinToString("/")

    private companion object {
        const val READ_ONLY = "r"
    }
}

internal fun Cursor.findString(column: String): String? = getColumnIndex(column).let { if (it < 0) null else getString(it) }

internal fun Cursor.findNumber(column: String): Long? = getColumnIndex(column).let { if (it < 0 || isNull(it)) null else getLong(it) }

internal val DOCUMENT_COLUMNS = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED)

internal const val OPEN_TIMEOUT_MS = 20_000L

internal suspend fun <T> openDocumentInTime(
    timeoutMs: Long = OPEN_TIMEOUT_MS,
    open: (CancellationSignal) -> T?,
): Result<T?>? =
    withTimeoutOrNull(timeoutMs) {
        suspendCancellableCoroutine<Result<T?>> { waiting ->
            val signal = CancellationSignal()
            waiting.invokeOnCancellation { signal.cancel() }
            Dispatchers.IO.asExecutor().execute {
                val result = BrokerLog.catchAndRecordFailure("Shared document could not be opened") { open(signal) }
                waiting.resume(result) { _, late, _ -> (late.getOrNull() as? AutoCloseable)?.close() }
            }
        }
    }
