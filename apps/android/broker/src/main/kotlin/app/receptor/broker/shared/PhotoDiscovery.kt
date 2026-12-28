package app.receptor.broker.shared

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.MediaStore
import android.provider.OpenableColumns
import app.receptor.broker.BrokerLog
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import receptor.core.Clock
import receptor.core.shared.AccessiblePhoto
import receptor.core.shared.IndexedPhoto
import receptor.core.shared.PhotoDiscoveryResult
import receptor.core.shared.PhotoIdentity
import receptor.core.shared.PhotoIndexPlan
import receptor.core.shared.PhotoSource
import receptor.core.shared.SharedFiles
import receptor.core.shared.SharedItem
import receptor.core.shared.SharedPhoto
import receptor.core.shared.toAccessiblePhoto
import receptor.core.toHex
import java.io.FileNotFoundException
import java.nio.ByteBuffer
import java.security.MessageDigest
import kotlin.coroutines.cancellation.CancellationException

private const val DEFAULT_HASH_TIMEOUT_MS = OPEN_TIMEOUT_MS

internal interface PhotoDiscoverer {
    suspend fun findContentHash(photo: AccessiblePhoto, timeoutMs: Long = DEFAULT_HASH_TIMEOUT_MS): String?
    suspend fun listAllPhotos(shared: SharedFiles): PhotoDiscoveryResult
    suspend fun listAccessiblePhotos(shared: SharedFiles, connectionId: String): PhotoDiscoveryResult
    suspend fun findPhoto(id: String, shared: SharedFiles, connectionId: String): AccessiblePhoto?
    suspend fun verifyFolderPhoto(uri: String, item: SharedItem, id: String): AccessiblePhoto?
}

internal class AndroidPhotoDiscoverer(private val resolver: ContentResolver) : PhotoDiscoverer {
    override suspend fun listAllPhotos(shared: SharedFiles) =
        listPhotos(shared, shared.items.filter { it.connectionIds.isNotEmpty() })

    override suspend fun listAccessiblePhotos(shared: SharedFiles, connectionId: String) =
        listPhotos(shared, shared.listItemsFor(connectionId))

    override suspend fun findPhoto(id: String, shared: SharedFiles, connectionId: String): AccessiblePhoto? =
        if (PhotoIdentity.isFolderPhotoId(id)) listAccessiblePhotos(shared, connectionId).photos.find { it.id == id }
        else shared.findPhoto(id)?.let { (findPicked(it) as? PickedResult.Found)?.photo }

    override suspend fun verifyFolderPhoto(uri: String, item: SharedItem, id: String): AccessiblePhoto? =
        openDocumentInTime { signal ->
            resolver.query(Uri.parse(uri), DOCUMENT_COLUMNS, null, null, null, signal)?.use { rows ->
                if (!rows.moveToFirst() || rows.findString(Document.COLUMN_MIME_TYPE) == Document.MIME_TYPE_DIR) return@use null
                val name = rows.findString(Document.COLUMN_DISPLAY_NAME) ?: return@use null
                AccessiblePhoto(id, uri, PhotoSource.Folder(item.id, name, "${item.agentPath}/$name"), 0, 0, null,
                    rows.findNumber(Document.COLUMN_SIZE), rows.findNumber(Document.COLUMN_LAST_MODIFIED))
            }
        }?.getOrNull()

    private sealed interface PickedResult {
        data class Found(val photo: AccessiblePhoto) : PickedResult
        data object Missing : PickedResult
        data object Unreadable : PickedResult
    }

    private suspend fun findPicked(photo: SharedPhoto): PickedResult {
        val result = openDocumentInTime { signal ->
            resolver.query(Uri.parse(photo.uri), null, null, null, null, signal)?.use { rows ->
                if (!rows.moveToFirst()) return@use PickedResult.Missing
                PickedResult.Found(photo.toAccessiblePhoto().copy(
                    sizeBytes = rows.findNumber(OpenableColumns.SIZE),
                    modifiedMs = rows.findNumber(Document.COLUMN_LAST_MODIFIED)
                        ?: rows.findNumber(MediaStore.MediaColumns.DATE_MODIFIED)?.times(1000L),
                ))
            }
        } ?: return unreadablePick()
        return when (val error = result.exceptionOrNull()) {
            null -> result.getOrNull() ?: unreadablePick()
            is CancellationException -> throw error
            is FileNotFoundException, is SecurityException, is IllegalArgumentException -> PickedResult.Missing
            else -> PickedResult.Unreadable
        }
    }

    private fun unreadablePick(): PickedResult {
        BrokerLog.recordFailure("Shared photo query unavailable")
        return PickedResult.Unreadable
    }

    private suspend fun listPhotos(shared: SharedFiles, items: List<SharedItem>): PhotoDiscoveryResult {
        val photos = mutableListOf<AccessiblePhoto>()
        val unreadablePicked = mutableSetOf<String>()
        val unreadableFolders = mutableSetOf<String>()
        for (photo in shared.photos) {
            when (val result = findPicked(photo)) {
                is PickedResult.Found -> photos += result.photo
                PickedResult.Missing -> Unit
                PickedResult.Unreadable -> unreadablePicked += photo.id
            }
        }
        for (item in items.filter { it.isFolder }) {
            val complete = BrokerLog.catchAndRecordFailureRethrowingCancellation("Shared photo folder unavailable") {
                val tree = Uri.parse(item.uri)
                val folder = Folder(item, tree)
                folder.walk(DocumentsContract.getTreeDocumentId(tree), "", 0, photos)
                !folder.hasError
            }
            if (complete.getOrNull() != true) unreadableFolders += item.id
        }
        return PhotoDiscoveryResult(photos, unreadablePicked, unreadableFolders)
    }

    override suspend fun findContentHash(photo: AccessiblePhoto, timeoutMs: Long): String? {
        val size = photo.sizeBytes ?: return null
        if (size > PhotoImageLoader.MAX_INPUT_BYTES) return null
        return openDocumentInTime(timeoutMs) { signal ->
            resolver.openAssetFileDescriptor(Uri.parse(photo.uri), "r", signal)?.use { asset ->
                if (asset.length >= 0 && asset.length != size) return@openDocumentInTime null
                asset.createInputStream().use { input ->
                    val digest = MessageDigest.getInstance("SHA-256")
                    val buffer = ByteBuffer.allocateDirect(DEFAULT_BUFFER_SIZE)
                    var remaining = size
                    while (remaining > 0) {
                        signal.throwIfCanceled()
                        buffer.clear()
                        buffer.limit(minOf(remaining, buffer.capacity().toLong()).toInt())
                        val count = input.channel.read(buffer)
                        if (count <= 0) return@openDocumentInTime null
                        remaining -= count
                        buffer.flip()
                        digest.update(buffer)
                    }
                    digest.digest().toHex()
                }
            }
        }?.getOrNull()
    }

    private data class Child(val id: String, val name: String, val mime: String?, val sizeBytes: Long?, val modifiedMs: Long?)

    private inner class Folder(private val item: SharedItem, private val tree: Uri) {
        var hasError = false
            private set
        private val visited = mutableSetOf<String>()

        suspend fun walk(id: String, prefix: String, depth: Int, photos: MutableList<AccessiblePhoto>) {
            if (depth > MAX_DEPTH || !visited.add(id)) return
            for (child in listChildren(id)) {
                val path = prefix + child.name
                if (child.mime == Document.MIME_TYPE_DIR) {
                    walk(child.id, "$path/", depth + 1, photos)
                } else if (child.mime?.startsWith("image/") == true || PhotoIndexPlan.isPhotoFileName(child.name)) {
                    photos += AccessiblePhoto(
                        id = PhotoIdentity.forFolderPhoto(item.id, path),
                        uri = DocumentsContract.buildDocumentUriUsingTree(tree, child.id).toString(),
                        source = PhotoSource.Folder(item.id, path, "${item.agentPath}/$path"),
                        width = 0, height = 0, takenAtMs = null,
                        sizeBytes = child.sizeBytes, modifiedMs = child.modifiedMs,
                        documentKey = "${tree.authority.orEmpty()}\u0000${child.id}",
                    )
                }
            }
        }

        private suspend fun listChildren(id: String): List<Child> {
            val result = openDocumentInTime { signal ->
                val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, id)
                resolver.query(uri, DOCUMENT_COLUMNS, null, null, null, signal)?.use { rows ->
                    buildList {
                        while (rows.moveToNext()) {
                            val childId = rows.findString(Document.COLUMN_DOCUMENT_ID) ?: continue
                            val name = rows.findString(Document.COLUMN_DISPLAY_NAME) ?: continue
                            if (name.isEmpty() || '/' in name || name == "." || name == "..") continue
                            add(Child(childId, name, rows.findString(Document.COLUMN_MIME_TYPE),
                                rows.findNumber(Document.COLUMN_SIZE), rows.findNumber(Document.COLUMN_LAST_MODIFIED)))
                        }
                    }
                }
            }
            result?.getOrNull()?.let { return it }
            if (result?.isFailure != true) BrokerLog.recordFailure("Shared photo folder query unavailable")
            hasError = true
            return emptyList()
        }
    }

    private companion object {
        const val MAX_DEPTH = 16
    }
}

internal suspend fun PhotoDiscoverer.resolveDuplicateHashes(
    photos: List<AccessiblePhoto>,
    rows: Map<String, IndexedPhoto>,
    clock: Clock,
    deadlineMs: Long?,
    onlyAgainstPicked: Boolean,
): List<AccessiblePhoto> {
    val hashes = mutableMapOf<String, String>()
    for (photo in PhotoIndexPlan.listPhotosNeedingHash(photos, rows, onlyAgainstPicked)) {
        currentCoroutineContext().ensureActive()
        val timeoutMs = if (deadlineMs == null) DEFAULT_HASH_TIMEOUT_MS else {
            val timeLeftMs = deadlineMs - clock.now()
            if (timeLeftMs <= 0) break
            timeLeftMs
        }
        findContentHash(photo, timeoutMs)?.let { hashes[photo.id] = it }
    }
    return photos.map { photo ->
        val hash = hashes[photo.id] ?: PhotoIndexPlan.findContentHash(photo, rows[photo.id])
        if (hash == photo.contentHash) photo else photo.copy(contentHash = hash)
    }
}
