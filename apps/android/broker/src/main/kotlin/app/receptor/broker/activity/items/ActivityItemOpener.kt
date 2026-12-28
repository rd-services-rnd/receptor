package app.receptor.broker.activity.items

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import app.receptor.broker.apps.openIntent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream

internal enum class OpenResult { OPENED, UNREADABLE, NO_APP }

internal class ActivityItemOpener(private val app: BrokerApp) {
    private val copyFolder get() = File(app.cacheDir, COPIES)

    suspend fun open(context: Context, opening: ActivityItemOpening): OpenResult {
        val intent = BrokerLog.catchAndRecordFailureRethrowingCancellation("Activity item not opened") { buildIntent(opening) }
            .getOrNull() ?: return OpenResult.UNREADABLE
        return if (openIntent(context, intent)) OpenResult.OPENED else OpenResult.NO_APP
    }

    fun deleteCopies() {
        if (!copyFolder.deleteRecursively()) BrokerLog.recordFailure("Opened copy not removed")
    }

    private suspend fun buildIntent(opening: ActivityItemOpening): Intent = when (opening) {
        is ActivityItemOpening.Viewer -> opening.intent
        is ActivityItemOpening.LocalFile -> buildFileIntent(opening.file, opening.mimeType)
        is ActivityItemOpening.PickedPhoto -> buildFileIntent(copyPickedPhoto(opening), opening.mimeType)
        is ActivityItemOpening.SandboxFile -> buildFileIntent(copyFromSandbox(opening), opening.mimeType)
    }

    private fun buildFileIntent(file: File, mimeType: String): Intent =
        Intent(Intent.ACTION_VIEW)
            .setDataAndType(FileProvider.getUriForFile(app, "${app.packageName}$AUTHORITY_SUFFIX", file), mimeType)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

    private suspend fun copyFromSandbox(opening: ActivityItemOpening.SandboxFile): File = withContext(Dispatchers.IO) {
        val folder = createEmptyCopyFolder()
        val opened = app.codeSandboxes.openFile(opening.sandbox, opening.path) ?: throw IOException("Sandbox file unavailable")
        opened.input.use { createCopy(folder, opening.path, opened.sizeBytes, it) }
    }

    private suspend fun copyPickedPhoto(opening: ActivityItemOpening.PickedPhoto): File = withContext(Dispatchers.IO) {
        val folder = createEmptyCopyFolder()
        val opened = app.contentResolver.openAssetFileDescriptor(opening.uri, "r") ?: throw IOException("Picked photo unavailable")
        opened.use { photo -> photo.createInputStream().use { createCopy(folder, opening.name, photo.length, it) } }
    }

    private fun createEmptyCopyFolder(): File {
        deleteCopies()
        if (!copyFolder.mkdirs()) throw IOException("No folder for the copy")
        return copyFolder
    }

    private fun createCopy(folder: File, path: String, sizeBytes: Long, input: InputStream): File {
        if (sizeBytes > app.cacheDir.usableSpace) throw IOException("No room for the copy")
        return File(folder, path.substringAfterLast('/')).also { copy -> copy.outputStream().use { input.copyTo(it) } }
    }

    private companion object {
        const val AUTHORITY_SUFFIX = ".opened"
        const val COPIES = "opened"
    }
}
