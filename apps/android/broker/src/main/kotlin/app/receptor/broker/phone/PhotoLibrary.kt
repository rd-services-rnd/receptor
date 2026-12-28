package app.receptor.broker.phone

import android.content.ContentValues
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns
import android.system.Os
import android.system.OsConstants
import android.webkit.MimeTypeMap
import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import receptor.core.cli.AgentLabel
import receptor.core.cli.PhotosSave
import receptor.core.cli.Reason
import receptor.core.cli.Reasons
import receptor.core.wire.FileReply
import java.io.File
import java.io.FileInputStream
import java.io.IOException

internal class PhotoLibrary(private val app: BrokerApp) {
    suspend fun save(source: PhotosSave.Source): PhotosSave.Saved =
        BrokerLog.catchAndRecordFailureRethrowingCancellation("Gallery save failed") {
            val copy = File.createTempFile("gallery-", null, app.cacheDir)
            try {
                copyFromWorkspace(source, copy)
                publish(copy, File(source.path).nameWithoutExtension)
            } finally {
                if (!copy.delete()) BrokerLog.recordFailure("Gallery staging file removal failed")
            }
        }.getOrElse {
            if (it is receptor.core.cli.CommandFailure) throw it
            throw Reasons.fail(Reason.FAILED, "Couldn't save the file to Photos.")
        }

    private suspend fun copyFromWorkspace(source: PhotosSave.Source, copy: File) {
        val assignment = source.assignment
        val input = if (assignment == null) {
            val fd = Os.open(source.path, OsConstants.O_RDONLY or OsConstants.O_NONBLOCK or OsConstants.O_NOFOLLOW, 0)
            try {
                ParcelFileDescriptor.AutoCloseInputStream(ParcelFileDescriptor.dup(fd))
            } finally {
                Os.close(fd)
            }
        } else {
            val sandbox = FileReply.Sandbox(assignment.slot, assignment.id)
            app.codeSandboxes.openFile(sandbox, source.path)?.input ?: throw Reasons.fail(Reason.NOT_FOUND, "Choose a workspace file.")
        }
        input.use {
            val stream = it as FileInputStream
            val stat = Os.fstat(stream.fd)
            source.requireRegularFile(OsConstants.S_ISREG(stat.st_mode))
            ParcelFileDescriptor.dup(stream.fd).use { fd ->
                source.requireInsideHome(Os.readlink("/proc/self/fd/${fd.fd}"))
            }
            source.requireSize(stat.st_size)
            copy.outputStream().use { output ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                var total = 0L
                while (true) {
                    val count = stream.read(buffer)
                    if (count < 0) break
                    total += count
                    source.requireSize(total)
                    output.write(buffer, 0, count)
                }
                if (total != stat.st_size) throw IOException("File size changed")
            }
        }
    }

    private fun getMimeType(file: File): String {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth > 0 && bounds.outHeight > 0) {
            bounds.outMimeType?.takeIf { it.startsWith("image/") }?.let { return it }
        }
        val video = BrokerLog.catchAndRecordFailure("Video inspection failed") {
            MediaMetadataRetriever().use { reader ->
                file.inputStream().use { reader.setDataSource(it.fd) }
                if (reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) == "yes") {
                    reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE)
                } else null
            }
        }.getOrNull()
        return video?.takeIf { it.startsWith("video/") }
            ?: throw Reasons.fail(Reason.FAILED, "Choose an image or video.")
    }

    private fun publish(file: File, stem: String): PhotosSave.Saved {
        val mime = getMimeType(file)
        val extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)
            ?: throw Reasons.fail(Reason.FAILED, "Unsupported media format.")
        val base = stem.filterNot(AgentLabel::isUnsafe).trim(' ', '.').take(50).ifBlank { "Receptor" }
        val video = mime.startsWith("video/")
        val directory = if (video) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES
        val collection = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val values = ContentValues().apply {
            put(MediaColumns.DISPLAY_NAME, "$base.$extension")
            put(MediaColumns.MIME_TYPE, mime)
            put(MediaColumns.RELATIVE_PATH, "$directory/Receptor")
            put(MediaColumns.IS_PENDING, 1)
        }
        val resolver = app.contentResolver
        val uri = resolver.insert(collection, values) ?: throw IOException("Gallery insert failed")
        var published = false
        try {
            val stream = resolver.openOutputStream(uri) ?: throw IOException("Gallery stream unavailable")
            stream.use { output -> file.inputStream().use { it.copyTo(output) } }
            val ready = ContentValues().apply { put(MediaColumns.IS_PENDING, 0) }
            if (resolver.update(uri, ready, null, null) != 1) throw IOException("Gallery update failed")
            val name = resolver.query(uri, arrayOf(MediaColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            } ?: throw IOException("Gallery name unavailable")
            published = true
            return PhotosSave.Saved(uri.toString(), name, mime, file.length())
        } finally {
            if (!published) BrokerLog.runOrLetRecorderHandleFailure("Gallery cleanup failed") {
                if (resolver.delete(uri, null, null) != 1) BrokerLog.recordFailure("Gallery row missing")
            }
        }
    }
}
