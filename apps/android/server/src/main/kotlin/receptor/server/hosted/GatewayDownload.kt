package receptor.server.hosted

import io.ktor.http.HttpHeaders
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import receptor.core.gateway.GatewayReply
import receptor.server.files.ChunkingOutputStream
import receptor.server.files.Download
import receptor.server.files.zip
import java.io.EOFException
import java.io.File
import java.io.InputStream

internal class GatewayDownload(private val download: Download) {
    private val wholeFileBytes: Long? = when (download) {
        is Download.WholeFile -> download.file.length()
        is Download.SandboxFile -> download.opened.sizeBytes
        is Download.ZippedFolder -> null
    }

    val headers: Map<String, String> = buildMap {
        put(HttpHeaders.ContentType, download.contentType.toString())
        put(HttpHeaders.ContentDisposition, download.buildDisposition())
        wholeFileBytes?.let { put(HttpHeaders.ContentLength, it.toString()) }
    }

    suspend fun stream(sendChunk: suspend (ByteArray) -> Unit) {
        when (download) {
            is Download.WholeFile -> download.file.inputStream().use { streamFile(it, checkNotNull(wholeFileBytes), sendChunk) }
            is Download.SandboxFile -> streamFile(download.opened.input, checkNotNull(wholeFileBytes), sendChunk)
            is Download.ZippedFolder -> streamZip(download.folder, sendChunk)
        }
    }

    private suspend fun streamFile(input: InputStream, length: Long, sendChunk: suspend (ByteArray) -> Unit) {
        val buffer = ByteArray(GatewayReply.MAX_BINARY_CHUNK_BYTES)
        var remaining = length
        while (remaining > 0) {
            val read = withContext(Dispatchers.IO) { input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt()) }
            if (read < 0) throw EOFException("file ended before its length")
            sendChunk(buffer.copyOf(read))
            remaining -= read
        }
    }

    private suspend fun streamZip(folder: File, sendChunk: suspend (ByteArray) -> Unit) = coroutineScope {
        val chunks = Channel<ByteArray>(QUEUED_CHUNKS)
        launch(Dispatchers.IO) {
            try {
                zip(folder, ChunkingOutputStream(GatewayReply.MAX_BINARY_CHUNK_BYTES) { chunks.trySendBlocking(it).getOrThrow() })
                chunks.close()
            } catch (e: Exception) {
                chunks.close(e)
                throw e
            }
        }
        try {
            for (chunk in chunks) sendChunk(chunk)
        } finally {
            chunks.cancel()
        }
    }

    private companion object {
        const val QUEUED_CHUNKS = 2
    }
}
