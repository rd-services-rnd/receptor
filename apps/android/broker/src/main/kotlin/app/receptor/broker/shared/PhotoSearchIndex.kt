package app.receptor.broker.shared

import app.receptor.broker.BrokerLog
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import receptor.core.Clock
import receptor.core.shared.AccessiblePhoto
import receptor.core.shared.IndexReconciliation
import receptor.core.shared.IndexedPhoto
import receptor.core.shared.PhotoDiscoveryResult
import receptor.core.shared.PhotoIdentity
import receptor.core.shared.PhotoIndexDeletion
import receptor.core.shared.PhotoIndexPlan
import receptor.core.shared.PhotoSearchAvailability.PREPARING
import receptor.core.shared.PhotoSearchAvailability.READY
import receptor.core.shared.PhotoSearchRequest
import receptor.core.shared.PhotoSearchResult
import receptor.core.shared.PhotoSearchSettings
import receptor.core.shared.PhotoSearchState
import receptor.core.shared.PhotoSearchStore
import receptor.core.shared.PhotoSearchSwitch
import receptor.core.shared.PhotoSheetRequest
import receptor.core.shared.PhotoSheetResult
import receptor.core.shared.PhotoSource
import receptor.core.shared.PhotoSubjects
import receptor.core.shared.PhotoTextSearch
import receptor.core.shared.RenderedPhoto
import receptor.core.shared.SharedFiles
import java.util.concurrent.atomic.AtomicInteger

internal class PhotoSearchIndex(
    private val getShared: () -> SharedFiles,
    getSettings: () -> PhotoSearchSettings,
    private val listSubjects: () -> List<String>,
    private val storage: PhotoIndexStorage,
    private val discoverer: PhotoDiscoverer,
    private val analyzer: PhotoAnalyzer,
    private val renderPhoto: suspend (AccessiblePhoto, Int) -> RenderedPhoto?,
    private val clock: Clock,
    private val sheets: ContactSheetBuilder,
    private val searchBudgetMs: Long = DEFAULT_SEARCH_BUDGET_MS,
    private val recordEvent: (String) -> Unit = BrokerLog::recordEvent,
    private val onIndexChanged: () -> Unit = {},
    private val getPendingDeletion: () -> PhotoIndexDeletion = { PhotoIndexDeletion.NONE },
    private val addPendingDeletion: (PhotoIndexDeletion) -> Unit = {},
    private val clearPendingDeletion: (PhotoIndexDeletion) -> Unit = {},
    private val recordFailure: (String) -> Unit = BrokerLog::recordFailure,
) : PhotoSearchStore {
    private val readSettings = getSettings
    private val foregroundActive = AtomicInteger(0)
    private val cleanup = PhotoIndexCleanup(storage, analyzer, readSettings, getPendingDeletion, clearPendingDeletion, recordFailure, onIndexChanged)
    private val writeMutex = cleanup.writeMutex
    private val generation = cleanup.generation

    override fun getState(): PhotoSearchState {
        val raw = readSettings()
        return PhotoSearchState(
            raw,
            analyzer.getAvailability(PhotoSearchSwitch.SUBJECT, raw.isSubjectOn),
            analyzer.getAvailability(PhotoSearchSwitch.TEXT, raw.isTextOn),
        )
    }

    override suspend fun ensureReady(needsSubject: Boolean, needsText: Boolean): PhotoSearchState {
        val raw = readSettings()
        if (needsSubject && raw.isSubjectOn) analyzer.ensureReady(PhotoSearchSwitch.SUBJECT)
        if (needsText && raw.isTextOn && readSettings().isTextOn) analyzer.ensureReady(PhotoSearchSwitch.TEXT)
        return getState()
    }

    private fun requireModels(requested: PhotoSearchSettings) {
        val state = getState()
        if (requested.isSubjectOn && state.subjectAvailability != READY || requested.isTextOn && state.textAvailability != READY) {
            state.findRefusal(requested.isSubjectOn, requested.isTextOn, "")?.let { throw it }
        }
    }

    override fun listKnownSubjects() = listSubjects()

    override suspend fun findPhoto(id: String, connectionId: String): AccessiblePhoto? {
        val shared = getShared()
        val row = if (PhotoIdentity.isFolderPhotoId(id)) cleanup.readRow(id) else null
        val verified = row?.let { cached ->
            val folderId = cached.folderItemId ?: return@let null
            val folder = shared.findItem(folderId)?.takeIf { it.isFolder && it.isSharedWith(connectionId) } ?: return null
            discoverer.verifyFolderPhoto(cached.uri, folder, id)
        }
        val found = verified ?: discoverer.findPhoto(id, shared, connectionId) ?: return null
        return found.takeIf { PhotoIndexPlan.isPhotoAccessible(it, getShared(), connectionId) }
    }

    override suspend fun buildSheet(request: PhotoSheetRequest): PhotoSheetResult? {
        foregroundActive.incrementAndGet()
        return try {
            BrokerLog.catchAndRecordFailureRethrowingCancellation("Photo contact sheet could not be built") {
                val discovered = discoverer.listAccessiblePhotos(getShared(), request.connectionId).photos.associateBy { it.id }
                sheets.build(request) { id, connectionId ->
                    discovered[id]?.takeIf { PhotoIndexPlan.isPhotoAccessible(it, getShared(), connectionId) }
                }
            }.getOrNull()
        } finally {
            foregroundActive.decrementAndGet()
        }
    }

    override suspend fun render(photo: AccessiblePhoto, maxPx: Int) = renderPhoto(photo, maxPx)

    override suspend fun search(request: PhotoSearchRequest): PhotoSearchResult {
        val deadlineMs = clock.now() + searchBudgetMs - minOf(RESULT_RESERVE_MS, searchBudgetMs / 10)
        flushPendingDeletion()
        foregroundActive.incrementAndGet()
        try {
            val discovered = discoverer.listAccessiblePhotos(getShared(), request.connectionId)
            val start = generation.get()
            val rows = cleanup.readRows().toMutableMap()
            val candidates = PhotoIndexPlan.filterAccessible(discovered.photos, getShared(), request.connectionId)
            val photos = discoverer.resolveDuplicateHashes(candidates, rows, clock, deadlineMs, onlyAgainstPicked = false)
            val subjectWords = request.subject?.let(PhotoSubjects::normalizeWords)
            val textTerms = request.text?.let(PhotoTextSearch::parseQueryTerms)
            val requested = PhotoSearchSettings(subjectWords != null, textTerms != null)
            if (requested.isAnyOn && !getPendingDeletion().blocks(requested)) {
                requireModels(requested)
                val work = PhotoIndexPlan.deduplicate(photos, rows).filter {
                    PhotoIndexPlan.isCandidateForDateRange(it, rows[it.id], request.sinceMs, request.untilMs, true) &&
                        needsAnalysis(it, rows[it.id], requested)
                }.map { PhotoIndexPlan.photoForAnalysis(it, rows[it.id]) }
                for (photo in PhotoIndexPlan.sortNewestFirst(work)) {
                    currentCoroutineContext().ensureActive()
                    if (clock.now() >= deadlineMs || !readSettings().allows(requested) || generation.get() != start) break
                    if (!PhotoIndexPlan.isPhotoAccessible(photo, getShared(), request.connectionId)) continue
                    val timeoutMs = maxOf(1L, deadlineMs - clock.now())
                    val row = withTimeoutOrNull(timeoutMs) {
                        analyzeAndSave(photo, rows[photo.id], requested, start, timeoutMs)
                    }
                    if (row == null) requireModels(requested) else rows[photo.id] = row
                }
                requireModels(requested)
            }
            val accessible = PhotoIndexPlan.filterAccessible(photos, getShared(), request.connectionId)
            val pending = getPendingDeletion()
            if (!readSettings().allows(requested) || pending == PhotoIndexDeletion.ALL || pending.blocks(requested) || generation.get() != start) {
                rows.clear()
            }
            return PhotoIndexPlan.evaluateSearch(
                PhotoIndexPlan.deduplicate(accessible, rows), rows, subjectWords, textTerms, request.sinceMs, request.untilMs, request.limit,
                analyzer.labellerVersion, analyzer.textVersion, hasUnreadableFolder = discovered.hasUnreadable,
            )
        } finally {
            foregroundActive.decrementAndGet()
        }
    }

    private fun PhotoSearchSettings.allows(requested: PhotoSearchSettings) =
        (!requested.isSubjectOn || isSubjectOn) && (!requested.isTextOn || isTextOn)

    private suspend fun plan(
        discovery: PhotoDiscoveryResult,
        rows: Map<String, IndexedPhoto>,
        settings: PhotoSearchSettings,
    ): IndexReconciliation {
        val photos = discoverer.resolveDuplicateHashes(discovery.photos, rows, clock, deadlineMs = null, onlyAgainstPicked = true)
        return PhotoIndexPlan.planReconciliation(discovery.copy(photos = photos), getShared(), rows, settings, analyzer.labellerVersion, analyzer.textVersion)
    }

    private fun IndexReconciliation.listWork() =
        PhotoIndexPlan.sortNewestFirst((photosNeedingLabels + photosNeedingText).distinctBy { it.id })

    suspend fun indexInBackground(shouldContinue: () -> Boolean) = indexInBackground(shouldContinue, allowIndexing = { true })

    suspend fun indexInBackground(shouldContinue: () -> Boolean, allowIndexing: () -> Boolean = { true }): Boolean {
        if (!flushPendingDeletion()) return true
        val raw = readSettings()
        if (!raw.isAnyOn) return false
        if (!allowIndexing()) return true
        val start = generation.get()
        fun shouldYield() = !shouldContinue() || foregroundActive.get() > 0 || generation.get() != start || !readSettings().isAnyOn
        if (shouldYield()) return true
        val state = ensureReady(raw.isSubjectOn, raw.isTextOn)
        val preparing = PhotoSearchSwitch.entries.any { state.settings.isOn(it) && state.availabilityOf(it) == PREPARING }
        val settings = PhotoSearchSettings(
            state.settings.isSubjectOn && state.subjectAvailability == READY,
            state.settings.isTextOn && state.textAvailability == READY,
        )
        if (!settings.isAnyOn && indexSizeBytes() == 0L) return preparing
        if (shouldYield()) return true
        val photos = discoverer.listAllPhotos(getShared())
        if (shouldYield()) return true
        val rows = cleanup.readRows()
        val reconciliation = plan(photos, rows, settings)
        if (shouldYield()) return true
        var changed = deleteMissing(reconciliation.idsToDelete, start)
        val work = reconciliation.listWork()
        var processed = 0
        var remaining = 0
        try {
            for (photo in work) {
                currentCoroutineContext().ensureActive()
                if (shouldYield()) return true
                val row = analyzeAndSave(photo, rows[photo.id], settings, start)
                if (row == null) {
                    val current = getState()
                    if (PhotoSearchSwitch.entries.any { settings.isOn(it) && current.availabilityOf(it) != READY }) {
                        return PhotoSearchSwitch.entries.any {
                            val status = current.availabilityOf(it)
                            current.settings.isOn(it) && (status == READY || status == PREPARING)
                        }
                    }
                } else changed = true
                if (row == null || needsAnalysis(photo, row, settings)) remaining++ else processed++
            }
        } finally {
            if (changed) onIndexChanged()
        }
        recordEvent("Photo background indexing processed=$processed remaining=$remaining")
        return remaining > 0 || preparing
    }

    private fun needsAnalysis(photo: AccessiblePhoto, row: IndexedPhoto?, settings: PhotoSearchSettings) =
        settings.isSubjectOn && PhotoIndexPlan.needsLabels(photo, row, analyzer.labellerVersion) ||
            settings.isTextOn && PhotoIndexPlan.needsText(photo, row, analyzer.textVersion)

    private suspend fun analyzeAndSave(
        photo: AccessiblePhoto,
        row: IndexedPhoto?,
        requested: PhotoSearchSettings,
        start: Int,
        timeoutMs: Long = OPEN_TIMEOUT_MS,
    ): IndexedPhoto? {
        if (!readSettings().allows(requested) || getPendingDeletion().blocks(requested) || !isShared(photo)) return null
        val needLabels = requested.isSubjectOn && PhotoIndexPlan.needsLabels(photo, row, analyzer.labellerVersion)
        val needText = requested.isTextOn && PhotoIndexPlan.needsText(photo, row, analyzer.textVersion)
        val outcome = analyzer.analyze(photo, needLabels, needText, timeoutMs)
        if (outcome == PhotoAnalysisOutcome.TemporaryFailure) return null
        return writeMutex.withLock {
            currentCoroutineContext().ensureActive()
            val pending = getPendingDeletion()
            if (pending.blocks(requested)) return@withLock null
            val settings = readSettings().let {
                PhotoSearchSettings(it.isSubjectOn && !pending.blocks(PhotoSearchSwitch.SUBJECT), it.isTextOn && !pending.blocks(PhotoSearchSwitch.TEXT))
            }
            if (generation.get() != start || !settings.allows(requested) || !isShared(photo)) return@withLock null
            val previous = storage.findRow(photo.id)?.takeUnless { PhotoIndexPlan.hasChanged(photo, it) }
            val contentHash = photo.contentHash ?: previous?.contentHash
            val folderId = (photo.source as? PhotoSource.Folder)?.itemId
            if (outcome == PhotoAnalysisOutcome.PermanentFailure) {
                return@withLock IndexedPhoto(
                    photo.id, photo.uri, photo.sizeBytes, photo.modifiedMs, photo.takenAtMs ?: photo.modifiedMs?.takeIf { it > 0 },
                    photo.width, photo.height, labels = null,
                    labellerVersion = if (settings.isSubjectOn) analyzer.labellerVersion else 0,
                    recognizedText = null,
                    textVersion = if (settings.isTextOn) analyzer.textVersion else 0,
                    folderItemId = folderId, isUnreadable = true, contentHash = contentHash,
                ).also(storage::saveRow)
            }
            val analysis = (outcome as PhotoAnalysisOutcome.Success).analysis
            val labels = analysis.labels.takeIf { needLabels }
            val text = analysis.recognizedText.takeIf { needText }
            IndexedPhoto(
                photo.id, photo.uri, photo.sizeBytes, photo.modifiedMs, analysis.takenAtMs,
                analysis.width, analysis.height,
                if (settings.isSubjectOn) labels ?: previous?.labels else null,
                if (!settings.isSubjectOn) 0 else if (labels != null) analyzer.labellerVersion else previous?.labellerVersion ?: 0,
                if (settings.isTextOn) text ?: previous?.recognizedText else null,
                if (!settings.isTextOn) 0 else if (text != null) analyzer.textVersion else previous?.textVersion ?: 0,
                folderItemId = folderId, contentHash = contentHash,
            ).also(storage::saveRow)
        }
    }

    private fun isShared(photo: AccessiblePhoto): Boolean {
        val shared = getShared()
        return when (val source = photo.source) {
            PhotoSource.Picked -> shared.findPhoto(photo.id)?.uri == photo.uri
            is PhotoSource.Folder -> shared.findItem(source.itemId)?.let { it.isFolder && it.connectionIds.isNotEmpty() } == true
        }
    }

    fun prepareSwitch(switch: PhotoSearchSwitch, forceRetry: Boolean) = analyzer.prepare(switch, forceRetry)

    fun hasPendingDeletion(): Boolean = getPendingDeletion().isPending

    suspend fun flushPendingDeletion(): Boolean = cleanup.flushPendingDeletion()

    suspend fun onSwitchChanged(switch: PhotoSearchSwitch, isOn: Boolean): Boolean {
        if (isOn) {
            prepareSwitch(switch, forceRetry = true)
            return true
        }
        return cleanup.attemptDeletion {
            analyzer.resetSwitch(switch)
            generation.incrementAndGet()
            addPendingDeletion(PhotoIndexDeletion.forSwitchOff(switch, readSettings()))
            val flushed = flushPendingDeletion()
            if (!flushed && !readSettings().isAnyOn) analyzer.close()
            flushed
        }
    }

    suspend fun clearAll(): Boolean = cleanup.attemptDeletion {
        addPendingDeletion(PhotoIndexDeletion.ALL)
        generation.incrementAndGet()
        flushPendingDeletion()
    }

    suspend fun pruneRemoved() {
        if (!flushPendingDeletion()) return
        if (!readSettings().isAnyOn) return
        val start = generation.get()
        val photos = discoverer.listAllPhotos(getShared())
        deleteMissing(plan(photos, cleanup.readRows(), PhotoSearchSettings()).idsToDelete, start)
    }

    private suspend fun deleteMissing(ids: Set<String>, start: Int): Boolean {
        if (ids.isEmpty()) return false
        return writeMutex.withLock {
            if (generation.get() != start || !readSettings().isAnyOn) return@withLock false
            storage.deleteIds(ids)
            true
        }
    }

    fun indexSizeBytes(): Long = storage.sizeBytes()

    private companion object {
        const val DEFAULT_SEARCH_BUDGET_MS = 15_000L
        const val RESULT_RESERVE_MS = 1_000L
    }
}
