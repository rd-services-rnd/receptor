package receptor.core.shared

import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset

data class IndexReconciliation(
    val idsToDelete: Set<String>,
    val photosNeedingLabels: List<AccessiblePhoto>,
    val photosNeedingText: List<AccessiblePhoto>,
)

object PhotoIndexPlan {
    private val extensions = setOf("jpg", "jpeg", "png", "webp", "heic", "heif", "gif", "bmp", "dng")

    fun isPhotoFileName(name: String): Boolean = name.substringAfterLast('.', "").lowercase() in extensions

    fun isBetween(takenAtMs: Long?, sinceMs: Long?, untilMs: Long?): Boolean {
        if (takenAtMs == null) return sinceMs == null && untilMs == null
        return takenAtMs in (sinceMs ?: Long.MIN_VALUE)..(untilMs ?: Long.MAX_VALUE)
    }

    fun isPhotoAccessible(photo: AccessiblePhoto, shared: SharedFiles, connectionId: String): Boolean =
        when (val source = photo.source) {
            PhotoSource.Picked -> shared.photos.any { it.id == photo.id && it.uri == photo.uri }
            is PhotoSource.Folder -> shared.findItem(source.itemId)?.let { it.isFolder && it.isSharedWith(connectionId) } == true
        }

    fun filterAccessible(photos: List<AccessiblePhoto>, shared: SharedFiles, connectionId: String): List<AccessiblePhoto> =
        photos.filter { isPhotoAccessible(it, shared, connectionId) }

    fun findContentHash(photo: AccessiblePhoto, row: IndexedPhoto?): String? =
        photo.contentHash ?: row?.takeUnless { hasChanged(photo, it) }?.contentHash

    fun effectivePhoto(photo: AccessiblePhoto, row: IndexedPhoto?): AccessiblePhoto {
        val known = photoForAnalysis(photo, row)
        if (known.takenAtMs != null) return known
        return known.copy(takenAtMs = known.modifiedMs?.takeIf { it > 0 })
    }

    fun photoForAnalysis(photo: AccessiblePhoto, row: IndexedPhoto?): AccessiblePhoto {
        if (row == null || hasChanged(photo, row)) return photo
        return photo.copy(
            takenAtMs = photo.takenAtMs ?: row.takenAtMs,
            contentHash = photo.contentHash ?: row.contentHash,
            width = if (photo.width == 0) row.width else photo.width,
            height = if (photo.height == 0) row.height else photo.height,
        )
    }

    fun isCandidateForDateRange(
        photo: AccessiblePhoto,
        row: IndexedPhoto?,
        sinceMs: Long?,
        untilMs: Long?,
        isIndexedSearch: Boolean,
    ): Boolean {
        val hasKnownDate = photo.takenAtMs != null || (row != null && !hasChanged(photo, row))
        if (hasKnownDate || !isIndexedSearch) return isBetween(effectivePhoto(photo, row).takenAtMs, sinceMs, untilMs)
        return sinceMs == null || (photo.modifiedMs != null && photo.modifiedMs >= sinceMs)
    }

    private data class PhotoFacts(val sizeBytes: Long, val takenAtMs: Long, val width: Int, val height: Int)

    private fun AccessiblePhoto.findFacts(): PhotoFacts? {
        if (sizeBytes == null || sizeBytes <= 0 || takenAtMs == null || width == 0 || height == 0) return null
        return PhotoFacts(sizeBytes, takenAtMs, width, height)
    }

    fun deduplicate(photos: List<AccessiblePhoto>, rows: Map<String, IndexedPhoto> = emptyMap()): List<AccessiblePhoto> =
        keepDistinctPhotos(photos, rows, onlyAgainstPicked = false)

    fun deduplicateAgainstPicked(
        photos: List<AccessiblePhoto>,
        rows: Map<String, IndexedPhoto> = emptyMap(),
    ): List<AccessiblePhoto> = keepDistinctPhotos(photos, rows, onlyAgainstPicked = true)

    private fun keepDistinctPhotos(
        photos: List<AccessiblePhoto>,
        rows: Map<String, IndexedPhoto>,
        onlyAgainstPicked: Boolean,
    ): List<AccessiblePhoto> {
        val uris = mutableSetOf<String>()
        val documentKeys = mutableSetOf<String>()
        val hashes = mutableSetOf<String>()
        val pickedFacts = mutableSetOf<PhotoFacts>()
        val (picked, folders) = photos.partition { it.source == PhotoSource.Picked }
        return (picked + folders).filter { photo ->
            val documentKey = photo.documentKey
            if (!onlyAgainstPicked && documentKey != null && !documentKeys.add(documentKey)) return@filter false
            if (photo.uri in uris) return@filter false
            val effective = effectivePhoto(photo, rows[photo.id])
            val hash = effective.contentHash
            val key = effective.findFacts()
            if (!onlyAgainstPicked || photo.source != PhotoSource.Picked) {
                if (hash != null && hash in hashes || key != null && key in pickedFacts) return@filter false
            }
            if (onlyAgainstPicked && photo.source != PhotoSource.Picked) return@filter true
            uris += photo.uri
            if (hash != null) hashes += hash
            if (key != null && photo.source == PhotoSource.Picked) pickedFacts += key
            true
        }
    }

    fun listPhotosNeedingHash(
        photos: List<AccessiblePhoto>,
        rows: Map<String, IndexedPhoto>,
        onlyAgainstPicked: Boolean = false,
    ): List<AccessiblePhoto> {
        if (onlyAgainstPicked && photos.none { it.source == PhotoSource.Picked }) return emptyList()
        val distinct = keepDistinctPhotos(photos, rows, onlyAgainstPicked)
        val firstSources = mutableMapOf<Long, String?>()
        val collisions = mutableSetOf<Long>()
        for (photo in distinct) {
            val size = photo.sizeBytes?.takeIf { it > 0 } ?: continue
            val folder = (photo.source as? PhotoSource.Folder)?.itemId
            if (onlyAgainstPicked && folder != null && size !in firstSources) continue
            if (size !in firstSources) firstSources[size] = folder
            else if (firstSources[size] != folder) collisions += size
        }
        return distinct.filter { it.sizeBytes != null && it.sizeBytes in collisions && findContentHash(it, rows[it.id]) == null }
    }

    fun sortNewestFirst(photos: List<AccessiblePhoto>): List<AccessiblePhoto> =
        photos.sortedWith(compareByDescending<AccessiblePhoto> { it.takenAtMs ?: it.modifiedMs ?: Long.MIN_VALUE }.thenBy { it.id })

    fun hasChanged(photo: AccessiblePhoto, row: IndexedPhoto): Boolean =
        row.uri != photo.uri || row.sizeBytes != photo.sizeBytes || row.modifiedMs != photo.modifiedMs

    fun needsLabels(photo: AccessiblePhoto, row: IndexedPhoto?, currentLabellerVersion: Int): Boolean =
        row == null || hasChanged(photo, row) || row.labellerVersion != currentLabellerVersion || (!row.isUnreadable && row.labels == null)

    fun needsText(photo: AccessiblePhoto, row: IndexedPhoto?, currentTextVersion: Int): Boolean =
        row == null || hasChanged(photo, row) || row.textVersion != currentTextVersion || (!row.isUnreadable && row.recognizedText == null)

    fun planReconciliation(
        discovery: PhotoDiscoveryResult,
        shared: SharedFiles,
        existingRows: Map<String, IndexedPhoto>,
        settings: PhotoSearchSettings,
        currentLabellerVersion: Int,
        currentTextVersion: Int,
    ): IndexReconciliation {
        val unique = deduplicateAgainstPicked(discovery.photos, existingRows)
        val photos = sortNewestFirst(unique.map { photoForAnalysis(it, existingRows[it.id]) })
        val present = photos.mapTo(mutableSetOf()) { it.id }
        val missing = existingRows.values.filter { row ->
            if (row.id in present) return@filter false
            val folderId = row.folderItemId
            val keep = if (folderId == null) {
                row.id in discovery.unreadablePickedIds && shared.findPhoto(row.id) != null
            } else {
                folderId in discovery.unreadableFolderIds &&
                    shared.findItem(folderId)?.let { it.isFolder && it.connectionIds.isNotEmpty() } == true
            }
            !keep
        }
        return IndexReconciliation(
            idsToDelete = missing.mapTo(mutableSetOf()) { it.id },
            photosNeedingLabels = photos.filter { settings.isSubjectOn && needsLabels(it, existingRows[it.id], currentLabellerVersion) },
            photosNeedingText = photos.filter { settings.isTextOn && needsText(it, existingRows[it.id], currentTextVersion) },
        )
    }

    fun evaluateSearch(
        accessible: List<AccessiblePhoto>,
        rows: Map<String, IndexedPhoto>,
        subjectQueryWords: List<String>?,
        textQueryTerms: List<String>?,
        sinceMs: Long?,
        untilMs: Long?,
        limit: Int,
        currentLabellerVersion: Int,
        currentTextVersion: Int,
        minConfidence: Float = PhotoSubjects.DEFAULT_MIN_CONFIDENCE,
        hasUnreadableFolder: Boolean = false,
    ): PhotoSearchResult {
        val indexed = subjectQueryWords != null || textQueryTerms != null
        val inDateRange = sortNewestFirst(accessible.filter {
            isCandidateForDateRange(it, rows[it.id], sinceMs, untilMs, indexed)
        }.map { effectivePhoto(it, rows[it.id]) })
        val hits = mutableListOf<PhotoSearchHit>()
        var searchedCount = 0
        var unreadablePhotoCount = 0
        for (photo in inDateRange) {
            val row = rows[photo.id]
            if (subjectQueryWords != null && needsLabels(photo, row, currentLabellerVersion)) continue
            if (textQueryTerms != null && needsText(photo, row, currentTextVersion)) continue
            if (indexed && row?.isUnreadable == true && !hasChanged(photo, row)) {
                unreadablePhotoCount++
                continue
            }
            searchedCount++
            if (hits.size >= limit) continue
            val labels = if (subjectQueryWords == null) emptyList() else
                PhotoSubjects.listMatchingLabels(row?.labels.orEmpty(), subjectQueryWords, minConfidence)
            if (subjectQueryWords != null && labels.isEmpty()) continue
            val snippet = if (textQueryTerms == null) null else {
                PhotoTextSearch.findSnippet(row?.recognizedText.orEmpty(), textQueryTerms) ?: continue
            }
            hits += PhotoSearchHit(photo, labels, snippet)
        }
        return PhotoSearchResult(hits, PhotoSearchCoverage(searchedCount, inDateRange.size, unreadablePhotoCount, hasUnreadableFolder))
    }
}

object ExifTime {
    private val datePattern = Regex("""([0-9]{4}):([0-9]{2}):([0-9]{2}) ([0-9]{2}):([0-9]{2}):([0-9]{2})""")
    private val offsetPattern = Regex("""Z|[+-](?:(?:0[0-9]|1[0-7]):[0-5][0-9]|18:00)""")

    fun parse(dateTime: String?, offsetTime: String?, zone: ZoneId): Long? {
        val match = datePattern.matchEntire(dateTime?.trim() ?: return null) ?: return null
        val (year, month, day, hour, minute, second) = match.destructured
        if (year == "0000" || month.toInt() !in 1..12 || !YearMonth.of(year.toInt(), month.toInt()).isValidDay(day.toInt())) return null
        if (hour.toInt() > 23 || minute.toInt() > 59 || second.toInt() > 59) return null
        val local = LocalDateTime.of(year.toInt(), month.toInt(), day.toInt(), hour.toInt(), minute.toInt(), second.toInt())
        val offset = offsetTime?.trim()?.takeIf(offsetPattern::matches)?.let(ZoneOffset::of)
        return local.atZone(offset ?: zone).toInstant().toEpochMilli()
    }

    fun resolve(exifDateTime: String?, exifOffsetTime: String?, modifiedMs: Long?, zone: ZoneId): Long? =
        parse(exifDateTime, exifOffsetTime, zone) ?: modifiedMs?.takeIf { it > 0 }
}
