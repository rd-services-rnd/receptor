package receptor.server.files

import io.ktor.http.content.PartData
import io.ktor.http.content.forEachPart
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.exhausted
import io.ktor.utils.io.jvm.javaio.toInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import receptor.core.files.FileSize
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

internal fun deleteFiles(files: List<File>) = files.forEach { it.delete() }

private const val MAX_FILES_PER_UPLOAD = 100

internal suspend fun receiveFiles(dir: File, maxBytes: Long, pathName: String?, exchange: FileExchange): List<Pair<File, Long>> {
    val created = mutableListOf<File>()
    val saved = mutableListOf<Pair<File, Long>>()
    var leftBytes = maxBytes
    try {
        val input = UploadInput.parse(exchange.contentType(), { pathName }, { exchange.queryParameters()["name"] })
        if (input is UploadInput.Multipart) {
            exchange.receiveMultipart(formFieldLimitBytes = maxBytes).forEachPart { part ->
                if (part is PartData.FileItem) {
                    val body = part.provider()
                    if (!isNoFileChosen(part.originalFileName, body)) {
                        check(saved.size < MAX_FILES_PER_UPLOAD) { "upload has more than $MAX_FILES_PER_UPLOAD files" }
                        val dest = createUniqueFile(dir, UploadName.parse(part.originalFileName)).also { created += it }
                        val n = withContext(Dispatchers.IO) { body.toInputStream().use { copyLimited(it, dest, leftBytes, maxBytes) } }
                        leftBytes -= n
                        saved += dest to n
                    }
                }
                part.dispose()
            }
        } else {
            val dest = createUniqueFile(dir, (input as UploadInput.Raw).name).also { created += it }
            val n = withContext(Dispatchers.IO) { exchange.receiveRawBody().toInputStream().use { copyLimited(it, dest, leftBytes, maxBytes) } }
            saved += dest to n
            requireWholeBody(n, exchange.declaredBodyBytes())
        }
    } catch (e: Exception) {
        deleteFiles(created)
        throw e
    }
    return saved
}

private suspend fun isNoFileChosen(fileName: String?, body: ByteReadChannel) = fileName.isNullOrEmpty() && body.exhausted()

private fun requireWholeBody(receivedBytes: Long, declaredBytes: Long?) {
    if (declaredBytes != null && receivedBytes != declaredBytes) throw IllegalStateException("upload ended after $receivedBytes of $declaredBytes bytes")
}

fun safeName(raw: String?): String {
    val base = raw?.substringAfterLast('/')?.substringAfterLast('\\')?.trim().orEmpty()
    val cleaned = base.map { if (it.isLetterOrDigit() || it in "._- ()") it else '_' }.joinToString("").trimStart('.')
    return cleaned.take(120).ifEmpty { "upload-${System.currentTimeMillis()}" }
}

private fun createUniqueFile(dir: File, input: UploadName): File {
    var attempt = 0
    while (true) {
        val f = File(dir, UploadName.buildCandidate(input.value, attempt))
        if (f.createNewFile()) return f
        attempt++
    }
}

private fun copyLimited(input: InputStream, dest: File, leftBytes: Long, maxBytes: Long): Long {
    var total = 0L
    try {
        dest.outputStream().use { out ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                total += n
                if (total > leftBytes) throw IllegalStateException("upload is larger than ${FileSize.toMegabytesText(maxBytes)}")
                out.write(buf, 0, n)
            }
        }
    } catch (e: Exception) {
        dest.delete()
        throw e
    }
    return total
}

fun zip(dir: File, out: OutputStream) {
    ZipOutputStream(out).use { z ->
        dir.walkTopDown().onEnter { Files.isDirectory(it.toPath(), NOFOLLOW_LINKS) }
            .filter { Files.isRegularFile(it.toPath(), NOFOLLOW_LINKS) }.forEach { f ->
            z.putNextEntry(ZipEntry(dir.name + "/" + f.relativeTo(dir).invariantSeparatorsPath).apply { time = f.lastModified() })
            f.inputStream().use { it.copyTo(z) }
            z.closeEntry()
        }
    }
}
