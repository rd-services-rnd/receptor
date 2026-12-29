package receptor.core.shared

import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PhotoIndexPlanTest {
    private val plan = PhotoIndexPlan
    private val picked = SharedPhoto("p", "picked", 10, 20, 100)
    private val folder = SharedItem("dir", "Photos", true, "folder", listOf("a"))
    private val photo = AccessiblePhoto("f", "image", PhotoSource.Folder("dir", "a.jpg", "shared/Photos/a.jpg"), 0, 0, null, 10, 200)
    private val row = IndexedPhoto("f", "image", 10, 200, 150, 40, 30, listOf(PhotoLabel("Bird", 0.7f)), 1, "Blue sky", 2)
    private val both = PhotoSearchSettings(true, true)

    @Test fun `folder identities separate the item and path and have a distinct prefix`() {
        val id = PhotoIdentity.forFolderPhoto("ab", "c")
        assertTrue(Regex("f_[0-9a-f]{12}").matches(id))
        assertTrue(PhotoIdentity.isFolderPhotoId(id))
        assertFalse(PhotoIdentity.isFolderPhotoId("p"))
        assertEquals(id, PhotoIdentity.forFolderPhoto("ab", "c"))
        assertNotEquals(id, PhotoIdentity.forFolderPhoto("a", "bc"))
        assertNotEquals(id, PhotoIdentity.forFolderPhoto("ab", "C"))
    }

    @Test fun `photo names need a supported final extension`() {
        for (extension in listOf("jpg", "JPEG", "png", "webP", "HEIC", "heif", "Gif", "bmp", "dng")) {
            assertTrue(plan.isPhotoFileName("photo.1.$extension"))
        }
        for (name in listOf("", "jpg", "photo.", "a.jpg.zip", "video.mp4", "photo.svg")) assertFalse(plan.isPhotoFileName(name))
    }

    @Test fun `both bounds are inclusive and unknown dates only appear without bounds`() {
        assertTrue(plan.isBetween(10, 10, 10))
        assertTrue(plan.isBetween(null, null, null))
        assertFalse(plan.isBetween(null, 0, null))
        assertFalse(plan.isBetween(null, null, 8))
        assertFalse(plan.isBetween(10, 11, null))
        assertFalse(plan.isBetween(10, null, 9))
        assertFalse(plan.isBetween(10, 11, 9))
    }

    @Test fun `picked ids and uris must still agree and folder grants belong to one connection`() {
        val shared = SharedFiles(listOf(picked), listOf(folder))
        val pick = picked.toAccessiblePhoto()
        assertEquals(AccessiblePhoto("p", "picked", PhotoSource.Picked, 10, 20, 100, null, null), pick)
        val photos = listOf(photo, pick, pick.copy(uri = "other"), pick.copy(id = "other"))
        assertEquals(listOf(photo, pick), plan.filterAccessible(photos, shared, "a"))
        assertEquals(listOf(pick), plan.filterAccessible(photos, shared, "b"))
        assertEquals(emptyList(), plan.filterAccessible(photos, SharedFiles.EMPTY, "a"))
        assertFalse(plan.isPhotoAccessible(photo, shared.withoutConnection("a"), "a"))
        assertFalse(plan.isPhotoAccessible(photo, shared.copy(items = listOf(folder.copy(isFolder = false))), "a"))
    }

    @Test fun `only current rows can supply missing dimensions and capture times`() {
        assertEquals(photo.copy(width = 40, height = 30, takenAtMs = 150), plan.effectivePhoto(photo, row))
        val known = photo.copy(width = 9, takenAtMs = 30)
        assertEquals(known.copy(height = 30), plan.effectivePhoto(known, row))
        assertEquals(known.copy(height = 30, takenAtMs = 30), plan.effectivePhoto(known, row.copy(takenAtMs = null)))
        assertEquals(photo.copy(takenAtMs = 200), plan.effectivePhoto(photo, null))
        assertEquals(picked.copy(takenAtMs = null).toAccessiblePhoto(), plan.effectivePhoto(picked.copy(takenAtMs = null).toAccessiblePhoto(), null))
        for (old in listOf(row.copy(uri = "old"), row.copy(sizeBytes = null), row.copy(modifiedMs = 1))) {
            assertTrue(plan.hasChanged(photo, old))
            assertEquals(photo.copy(takenAtMs = 200), plan.effectivePhoto(photo, old))
            assertTrue(plan.needsLabels(photo, old, 1))
            assertTrue(plan.needsText(photo, old, 2))
        }
    }

    @Test fun `an empty result is indexed but a missing or outdated result needs work`() {
        assertFalse(plan.needsLabels(photo, row.copy(labels = emptyList()), 1))
        assertFalse(plan.needsText(photo, row.copy(recognizedText = ""), 2))
        assertTrue(plan.needsLabels(photo, row.copy(labels = null), 1))
        assertTrue(plan.needsText(photo, row.copy(recognizedText = null), 2))
        assertTrue(plan.needsLabels(photo, row, 2))
        assertTrue(plan.needsText(photo, row, 3))
        assertTrue(plan.needsLabels(photo, null, 1))
        assertTrue(plan.needsText(photo, null, 2))
    }

    @Test fun `newest first uses capture then modification time with stable ties and unknown times last`() {
        val unknown = photo.copy(id = "a", modifiedMs = null)
        val tie = photo.copy(id = "b", takenAtMs = 200)
        val older = photo.copy(id = "c", takenAtMs = 100, modifiedMs = 500)
        assertEquals(listOf(tie, photo, older, unknown), plan.sortNewestFirst(listOf(unknown, older, photo, tie)))
    }

    @Test fun `reconciliation drops absent rows and queues new changed and outdated photos newest first`() {
        val fresh = photo.copy(id = "new", uri = "new", modifiedMs = 500)
        val changed = photo.copy(id = "changed", uri = "changed", modifiedMs = 300)
        val labels = photo.copy(id = "labels", uri = "labels", takenAtMs = 30, width = 1, height = 2)
        val text = labels.copy(id = "text", uri = "text", width = 3, takenAtMs = 40)
        val discovery = PhotoDiscoveryResult(listOf(photo, labels, changed, text, fresh))
        val shared = SharedFiles(items = listOf(folder))
        val rows = listOf(row, row.copy(id = "changed"), row.copy(id = "gone"),
            row.copy(id = "labels", uri = "labels", labellerVersion = 0), row.copy(id = "text", uri = "text", textVersion = 1)).associateBy { it.id }
        val result = plan.planReconciliation(discovery, shared, rows, both, 1, 2)
        assertEquals(setOf("gone"), result.idsToDelete)
        assertEquals(listOf(fresh, changed, labels), result.photosNeedingLabels)
        assertEquals(listOf(fresh, changed, text), result.photosNeedingText)
        assertEquals(result.copy(photosNeedingText = emptyList()), plan.planReconciliation(discovery, shared, rows, PhotoSearchSettings(true), 1, 2))
        assertEquals(result.copy(photosNeedingLabels = emptyList()), plan.planReconciliation(discovery, shared, rows, PhotoSearchSettings(false, true), 1, 2))
        assertEquals(IndexReconciliation(setOf("gone"), emptyList(), emptyList()), plan.planReconciliation(discovery, shared, rows, PhotoSearchSettings(), 1, 2))
    }

    private fun search(
        rows: List<IndexedPhoto>,
        subject: String? = "bird",
        text: String? = "sky",
        sinceMs: Long? = null,
        untilMs: Long? = null,
        limit: Int = 10,
        minConfidence: Float = 0.5f,
    ) = plan.evaluateSearch(
        listOf(photo, picked.toAccessiblePhoto()), rows.associateBy { it.id }, subject?.let { listOf(it) }, text?.let { listOf(it) },
        sinceMs, untilMs, limit, 1, 2, minConfidence,
    )

    @Test fun `coverage counts current rows in range even for non matches and after the limit`() {
        val other = row.copy(id = "p", uri = "picked", sizeBytes = null, modifiedMs = null)
        val result = search(listOf(other, row), limit = 1)
        assertEquals(PhotoSearchCoverage(2, 2), result.coverage)
        assertEquals(emptyList(), result.coverage.formatNotes())
        assertEquals(listOf(PhotoSearchHit(photo.copy(takenAtMs = 150, width = 40, height = 30), listOf("Bird"), "Blue sky")), result.hits)
        assertEquals(PhotoSearchCoverage(1, 1), search(listOf(row), sinceMs = 150, untilMs = 150).coverage)
        assertEquals(PhotoSearchCoverage(0, 0), search(listOf(row), sinceMs = 151).coverage)
        assertEquals(PhotoSearchCoverage(0, 2), search(emptyList(), sinceMs = 100).coverage)
        for (miss in listOf(search(listOf(row), text = "cloud"), search(listOf(row), subject = "cat"), search(listOf(row), minConfidence = 0.8f))) {
            assertEquals(emptyList(), miss.hits)
            assertEquals(PhotoSearchCoverage(1, 2), miss.coverage)
            assertEquals(listOf("Note: 1 of 2 photos searched so far. To see what's in recent ones, look through numbered sheets with --sheet."), miss.coverage.formatNotes())
        }
    }

    @Test fun `only requested indexes affect coverage and appear in results`() {
        val oldText = row.copy(textVersion = 1)
        val oldLabels = row.copy(labellerVersion = 0)
        for (stale in listOf(oldText, oldLabels, row.copy(uri = "other"), row.copy(sizeBytes = 9), row.copy(modifiedMs = 1))) {
            assertEquals(PhotoSearchResult(emptyList(), PhotoSearchCoverage(0, 2)), search(listOf(stale)))
        }
        val subject = search(listOf(oldText), text = null).hits.single()
        assertEquals(listOf("Bird"), subject.matchedLabels)
        assertNull(subject.snippet)
        val text = search(listOf(oldLabels), subject = null).hits.single()
        assertEquals(emptyList(), text.matchedLabels)
        assertEquals("Blue sky", text.snippet)
        val dates = search(emptyList(), null, null)
        assertEquals(listOf(PhotoSearchHit(photo.copy(takenAtMs = 200)), PhotoSearchHit(picked.toAccessiblePhoto())), dates.hits)
        assertEquals(PhotoSearchCoverage(2, 2), dates.coverage)
    }

    @Test fun `exif offsets override the supplied zone and missing offsets use it`() {
        val zone = ZoneOffset.ofHours(2)
        val time = "1970:01:01 02:00:00"
        assertEquals(0L, ExifTime.parse(time, null, zone))
        assertEquals(0L, ExifTime.parse(time, "invalid", zone))
        assertEquals(7_200_000L, ExifTime.parse(time, "Z", zone))
        assertEquals(1_800_000L, ExifTime.parse(time, "+01:30", zone))
        assertEquals(10_800_000L, ExifTime.parse(time, "-01:00", zone))
        assertEquals(0L, ExifTime.resolve(time, null, 123, zone))
    }

    @Test fun `invalid capture times fall back only to positive modification times`() {
        for (invalid in listOf(null, " ", "0000:00:00 00:00:00", "2023:02:29 12:00:00", "2020:13:01 12:00:00", "1970:01:01 24:00:00", "bad")) {
            assertNull(ExifTime.parse(invalid, null, ZoneOffset.UTC))
            assertEquals(123L, ExifTime.resolve(invalid, null, 123, ZoneOffset.UTC))
        }
        for (modified in listOf(null, 0L, -1L)) assertNull(ExifTime.resolve(null, null, modified, ZoneOffset.UTC))
    }

    @Test fun `only unreadable sources that remain shared protect missing rows`() {
        val discovery = PhotoDiscoveryResult(emptyList(), setOf(picked.id), setOf(folder.id))
        val rows = listOf(row.copy(folderItemId = folder.id), row.copy(id = picked.id), row.copy(id = "gone")).associateBy { it.id }
        fun deletions(shared: SharedFiles) = plan.planReconciliation(discovery, shared, rows, both, 1, 2).idsToDelete
        val shared = SharedFiles(listOf(picked), listOf(folder))
        assertEquals(setOf("gone"), deletions(shared))
        assertEquals(setOf("gone", picked.id), deletions(shared.copy(photos = emptyList())))
        assertEquals(rows.keys, deletions(SharedFiles()))
        assertEquals(setOf("gone", photo.id), deletions(shared.copy(items = listOf(folder.copy(connectionIds = emptyList())))))
    }

    @Test fun `permanent failures wait for changed inputs or models and count separately`() {
        val failed = row.copy(labels = null, recognizedText = null, isUnreadable = true)
        assertFalse(plan.needsLabels(photo, failed, 1))
        assertFalse(plan.needsText(photo, failed, 2))
        assertTrue(plan.needsLabels(photo, failed, 2))
        assertTrue(plan.needsText(photo, failed, 3))
        for (changed in listOf(photo.copy(uri = "new"), photo.copy(sizeBytes = 11), photo.copy(modifiedMs = 201))) {
            assertTrue(plan.needsLabels(changed, failed, 1))
            assertTrue(plan.needsText(changed, failed, 2))
        }
        for (count in listOf(1, 3)) {
            val photos = List(count) { photo.copy(id = "$it", uri = "$it") }
            val rows = photos.associate { it.id to failed.copy(id = it.id, uri = it.uri) }
            val result = plan.evaluateSearch(photos, rows, listOf("bird"), null, null, null, 10, 1, 2)
            assertTrue(result.hits.isEmpty())
            assertEquals(PhotoSearchCoverage(0, count, count), result.coverage)
            assertTrue(result.coverage.isComplete)
            val note = if (count == 1) "Note: 1 photo couldn't be read." else "Note: 3 photos couldn't be read."
            assertEquals(listOf(note), result.coverage.formatNotes())
            val dates = plan.evaluateSearch(photos, rows, null, null, null, null, 10, 1, 2)
            assertEquals(count, dates.hits.size)
            assertEquals(PhotoSearchCoverage(count, count), dates.coverage)
        }
    }

    @Test fun `unknown capture dates can precede the modification date`() {
        val later = photo.copy(modifiedMs = 1201)
        val earlier = photo.copy(modifiedMs = 1031)
        assertTrue(plan.isCandidateForDateRange(later, null, 1101, 1130, true))
        assertFalse(plan.isCandidateForDateRange(later, null, 1101, 1130, false))
        assertFalse(plan.isCandidateForDateRange(earlier, null, 1101, 1130, true))
        val result = plan.evaluateSearch(listOf(later, earlier), emptyMap(), null, listOf("sky"), 1101, 1130, 10, 1, 2)
        assertEquals(PhotoSearchCoverage(0, 1), result.coverage)
    }

    @Test fun `folder photos with matching dates sizes and dimensions remain distinct after indexing`() {
        val other = photo.copy(id = "second", uri = "second")
        val photos = listOf(photo, other)
        val rows = photos.associate { it.id to row.copy(id = it.id, uri = it.uri) }
        assertEquals(photos, plan.deduplicate(photos, rows))
    }

    @Test fun `picked photos take priority by uri content or indexed dimensions and capture time`() {
        val pick = picked.toAccessiblePhoto().copy(sizeBytes = 10, contentHash = "digest")
        for (duplicate in listOf(photo.copy(uri = pick.uri), photo.copy(contentHash = pick.contentHash),
            photo.copy(takenAtMs = 100, width = 10, height = 20))) {
            assertEquals(listOf(pick), plan.deduplicate(listOf(duplicate, pick)))
        }
        val indexed = row.copy(takenAtMs = 100, width = 10, height = 20)
        assertEquals(listOf(pick), plan.deduplicate(listOf(photo, pick), mapOf(photo.id to indexed)))
        assertEquals(listOf(pick, photo), plan.deduplicate(listOf(photo, pick)))
        val discovery = PhotoDiscoveryResult(listOf(photo.copy(contentHash = pick.contentHash), pick))
        val result = plan.planReconciliation(discovery, SharedFiles(), mapOf(photo.id to row), both, 1, 2)
        assertEquals(setOf(photo.id), result.idsToDelete)
        assertEquals(listOf(pick), result.photosNeedingLabels)
    }

    @Test fun `picked capture time wins while folders use indexed capture time`() {
        val pick = picked.toAccessiblePhoto()
        val cached = row.copy(id = pick.id, uri = pick.uri, sizeBytes = null, modifiedMs = null)
        assertEquals(100L, plan.effectivePhoto(pick, cached).takenAtMs)
        assertEquals(150L, plan.effectivePhoto(photo, row).takenAtMs)
    }

    private val nested = photo.copy(id = "nested", uri = "child", source = PhotoSource.Folder("camera", "a.jpg", "shared/Camera/a.jpg"))

    @Test fun `reconciliation keeps overlapping folders for different agents and removes only picked copies`() {
        val parent = folder.copy(name = "DCIM")
        val child = SharedItem("camera", "Camera", true, "DCIM/Camera", listOf("b"))
        val shared = SharedFiles(listOf(picked), listOf(parent, child))
        val folders = listOf(photo, nested).map { it.copy(documentKey = "document", contentHash = "same") }
        val duplicate = photo.copy(id = "copy", uri = "copy", contentHash = "picked")
        val rows = (folders + duplicate).associate {
            it.id to row.copy(id = it.id, uri = it.uri, folderItemId = (it.source as PhotoSource.Folder).itemId)
        }
        val pick = picked.toAccessiblePhoto().copy(contentHash = "picked")
        val discovery = PhotoDiscoveryResult(folders + duplicate + pick)
        assertEquals(setOf("copy"), plan.planReconciliation(discovery, shared, rows, both, 1, 2).idsToDelete)
        val second = pick.copy(id = "other", uri = "other")
        assertEquals(listOf(pick, second), plan.deduplicateAgainstPicked(listOf(pick, second, pick.copy(id = "again"))))
    }

    @Test fun `only unresolved positive sizes across sources need hashing`() {
        val pair = listOf(photo, nested)
        assertEquals(pair, plan.listPhotosNeedingHash(pair, emptyMap()))
        assertEquals(emptyList(), plan.listPhotosNeedingHash(pair, emptyMap(), onlyAgainstPicked = true))
        val overlap = pair.map { it.copy(documentKey = "document") }
        assertEquals(listOf(overlap.first()), plan.deduplicate(overlap))
        assertEquals(emptyList(), plan.listPhotosNeedingHash(overlap, emptyMap()))
        val pick = picked.toAccessiblePhoto().copy(sizeBytes = 10)
        val hashedFolder = overlap.first().copy(contentHash = "same")
        val hashedPick = pick.copy(contentHash = "same")
        assertEquals(listOf(hashedPick), plan.deduplicate(listOf(hashedFolder, overlap.last(), hashedPick)))
        assertEquals(emptyList(), plan.listPhotosNeedingHash(listOf(photo, photo.copy(id = "other", uri = "other")), emptyMap()))
        for (size in listOf(null, 0L, -1L)) {
            assertEquals(emptyList(), plan.listPhotosNeedingHash(pair.map { it.copy(sizeBytes = size) }, emptyMap()))
        }
        for (copy in listOf(photo.copy(uri = pick.uri), photo.copy(width = 10, height = 20, takenAtMs = 100))) {
            for (onlyPicked in listOf(false, true)) {
                assertEquals(emptyList(), plan.listPhotosNeedingHash(listOf(pick, copy), emptyMap(), onlyPicked))
            }
        }
    }

    @Test fun `stored hashes apply only to unchanged photos`() {
        val pick = picked.toAccessiblePhoto().copy(sizeBytes = 10)
        val pair = listOf(pick, photo)
        val cached = row.copy(contentHash = "cached")
        assertEquals("cached", plan.effectivePhoto(photo, cached).contentHash)
        for (onlyPicked in listOf(false, true)) {
            assertEquals(listOf(pick), plan.listPhotosNeedingHash(pair, mapOf(photo.id to cached), onlyPicked))
            for (old in listOf(cached.copy(uri = "old"), cached.copy(sizeBytes = 11), cached.copy(modifiedMs = 201))) {
                assertEquals(pair, plan.listPhotosNeedingHash(pair, mapOf(photo.id to old), onlyPicked))
            }
        }
    }
}
