package app.receptor.broker.shared

import android.net.Uri
import app.receptor.androidkit.AndroidImageCodec
import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import app.receptor.broker.abilities.Abilities
import app.receptor.broker.phone.findOwnSandbox
import app.receptor.broker.risk.markSessionUntrustedAndWarn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import receptor.core.cli.Call
import receptor.core.cli.Command
import receptor.core.files.FrontHome
import receptor.core.policy.Taint
import receptor.core.shared.AccessiblePhoto
import receptor.core.shared.AgentPath
import receptor.core.shared.FilePlace
import receptor.core.shared.FileReachText
import receptor.core.shared.FilesList
import receptor.core.shared.FilesRead
import receptor.core.shared.FilesRequest
import receptor.core.shared.PhotoSearchAvailability
import receptor.core.shared.PhotoSearchRequest
import receptor.core.shared.PhotoSearchStore
import receptor.core.shared.PhotoSheetRequest
import receptor.core.shared.PhotosGet
import receptor.core.shared.PhotosSheet
import receptor.core.shared.PhotosSearch
import receptor.core.shared.PhotosSubjects
import receptor.core.shared.ReachableFiles
import receptor.core.shared.RenderedPhoto
import receptor.server.files.SharedFileCopies
import receptor.shell.FrontHomes
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.io.OutputStream
import java.time.ZoneId

internal class SharedFilesAccess(private val app: BrokerApp) : SharedFileCopies {
    private val store = SharedFilesStore { app.db }
    private val frontHomes by lazy { FrontHomes(app.filesDir) }
    private val images = AndroidImageCodec(BrokerLog::recordFailure)
    private val files = ReachableFiles(store::get, { DocumentPlace(app.contentResolver, it) }, ::findOwnFolder)
    private val subjects by lazy { PhotoSubjectsCatalog(app.assets) }
    private val photoIndex by lazy {
        val loader = PhotoImageLoader(app.contentResolver)
        PhotoSearchIndex(
            getShared = store::get,
            getSettings = app.prefs::getPhotoSearchSettings,
            listSubjects = subjects::listSubjects,
            storage = PhotoIndexDb(File(app.noBackupFilesDir, "photo-search")),
            discoverer = AndroidPhotoDiscoverer(app.contentResolver),
            analyzer = MlKitPhotoAnalyzer(
                app.applicationContext, loader, ZoneId::systemDefault,
                clock = app.clock,
                scope = app.scope,
                isEnabled = { app.prefs.getPhotoSearchSettings().isOn(it) },
                onAvailabilityChanged = { availability ->
                    app.changed()
                    if (availability == PhotoSearchAvailability.READY && app.prefs.getPhotoSearchSettings().isAnyOn) {
                        PhotoIndexJobService.scheduleSoon(app, true, hasPendingPhotoDeletion())
                    } else if (availability == PhotoSearchAvailability.UNAVAILABLE) {
                        syncBackgroundIndexing()
                    }
                },
            ),
            renderPhoto = ::render,
            sheets = ContactSheetBuilder({ AndroidSheetSurface(it, loader) }, app.clock),
            clock = app.clock,
            onIndexChanged = app::changed,
            getPendingDeletion = app.prefs::getPendingPhotoIndexDeletion,
            addPendingDeletion = app.prefs::addPendingPhotoIndexDeletion,
            clearPendingDeletion = app.prefs::clearPendingPhotoIndexDeletion,
        )
    }
    val owner by lazy { SharedFilesOwner(app, store, PickedUris { app.contentResolver }, photoIndex) }

    private val photos = object : PhotoSearchStore {
        override fun getState() = photoIndex.getState()
        override suspend fun ensureReady(needsSubject: Boolean, needsText: Boolean) = photoIndex.ensureReady(needsSubject, needsText)
        override fun listKnownSubjects() = subjects.listSubjects()
        override suspend fun search(request: PhotoSearchRequest) = photoIndex.search(request)
        override suspend fun findPhoto(id: String, connectionId: String) = photoIndex.findPhoto(id, connectionId)
        override suspend fun buildSheet(request: PhotoSheetRequest) = withContext(Dispatchers.IO) { photoIndex.buildSheet(request) }
        override suspend fun render(photo: AccessiblePhoto, maxPx: Int) = photoIndex.render(photo, maxPx)
    }

    suspend fun indexInBackground(shouldContinue: () -> Boolean, allowIndexing: () -> Boolean = { true }) =
        photoIndex.indexInBackground(shouldContinue, allowIndexing)

    fun onConnectionDeleted() {
        if (app.prefs.getPhotoSearchSettings().isAnyOn) pruneRemovedInBackground()
        syncBackgroundIndexing()
    }

    fun pruneRemovedInBackground() {
        app.scope.launch(Dispatchers.IO) {
            BrokerLog.catchAndRecordFailureRethrowingCancellation("Removed photos could not be pruned") {
                photoIndex.pruneRemoved()
            }
        }
    }

    fun getPhotoSearchStatusLine(): String = photoIndex.getState().toStatusLine()

    fun hasPendingPhotoDeletion(): Boolean = app.prefs.getPendingPhotoIndexDeletion().isPending

    suspend fun retryPendingPhotoDeletion() {
        if (!hasPendingPhotoDeletion()) return
        photoIndex.flushPendingDeletion()
        syncBackgroundIndexing()
        app.changed()
    }

    fun syncBackgroundIndexing(startSoon: Boolean = false) {
        val hasPending = hasPendingPhotoDeletion()
        val enabled = app.prefs.getPhotoSearchSettings().isAnyOn && photoIndex.getState().effectiveSettings.isAnyOn
        if (startSoon) PhotoIndexJobService.scheduleSoon(app, enabled, hasPending)
        else PhotoIndexJobService.syncSchedule(app, enabled, hasPending)
    }

    fun listCommands(): List<Command> {
        val markPhotos: suspend (Call) -> Unit = { markSessionUntrustedAndWarn(app, it, "the photo information") }
        val markNames: suspend (Call) -> Unit = { markSessionUntrustedAndWarn(app, it, "the file list") }
        return listOf(
            PhotosSubjects(photos::listKnownSubjects),
            PhotosSearch(photos, ZoneId::systemDefault, { app.prefs.ownerName }, markPhotos),
            PhotosSheet(photos, markPhotos),
            PhotosGet(photos, markPhotos),
            FilesList(files, ZoneId::systemDefault, markNames),
            FilesRead(files) { app.sessions.mark(it.caller.connectionId, Taint.ViewedFile) },
            FilesRequest(OwnerFileRequests(app, store), { app.ids.short() }, { app.audit }, markNames),
        )
    }

    override suspend fun <T> withCopy(path: AgentPath.Shared, connectionId: String, use: (copy: File, shownPath: String) -> T): T {
        Abilities.findPicksRefusal(app, connectionId)?.let { throw it }
        val file = files.get(path, connectionId)
        if (file.facts.isFolder) throw FileReachText.buildFolder(file.path)
        return withContext(Dispatchers.IO) {
            val copy = File.createTempFile("shared-", file.facts.name.substringAfterLast('.', "").let { ".$it" }, app.cacheDir)
            try {
                file.read { stream -> copy.outputStream().use { copyWithinLimit(stream, it, file.facts.sizeBytes, file.path) } }
                use(copy, file.path)
            } finally {
                if (!copy.delete()) BrokerLog.recordFailure("Shared file copy not removed")
            }
        }
    }

    private fun findOwnFolder(connectionId: String): FilePlace? {
        if (findOwnSandbox(app, connectionId) != null) return null
        return OwnFolderPlace(frontHomes.getFolders(FrontHome.parse(connectionId)).home)
    }

    private fun copyWithinLimit(from: InputStream, to: OutputStream, sizeBytes: Long?, path: String) {
        val copied = from.copyAtMost(to, MAX_VIEW_BYTES)
        if (copied > MAX_VIEW_BYTES) throw FileReachText.buildTooBig(path, sizeBytes ?: copied)
    }

    private suspend fun render(photo: AccessiblePhoto, maxPx: Int): RenderedPhoto? = withContext(Dispatchers.IO) {
        BrokerLog.catchAndRecordFailure("Shared photo could not be opened") {
            app.contentResolver.openFileDescriptor(Uri.parse(photo.uri), "r")?.use { opened ->
                FileInputStream(opened.fileDescriptor).channel.use { images.render(it, maxPx, crop = null) }
            }
        }.getOrNull()?.let { RenderedPhoto(it.bytes, it.width, it.height) }
    }

    private companion object {
        const val MAX_VIEW_BYTES = 64L * 1024 * 1024
    }
}

private fun InputStream.copyAtMost(to: OutputStream, maxBytes: Long): Long {
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    var copied = 0L
    while (copied <= maxBytes) {
        val read = read(buffer)
        if (read < 0) return copied
        to.write(buffer, 0, read)
        copied += read
    }
    return copied
}
