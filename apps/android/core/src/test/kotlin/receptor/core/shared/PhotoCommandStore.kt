package receptor.core.shared

import receptor.core.shared.PhotoSearchAvailability.READY
import kotlin.test.assertEquals

internal class PhotoCommandStore(private val getShared: () -> SharedFiles) : PhotoSearchStore {
    var calls = 0
        private set
    val folderPhoto = AccessiblePhoto("f_1", "image", PhotoSource.Folder("i1", "a.jpg", "shared/Invoices/a.jpg"), 40, 30, 1_000, 2, 1_000)
    var searchSettings = PhotoSearchSettings()
    var subjectAvailability = READY
    var refreshedAvailability: PhotoSearchAvailability? = null
    var checks = 0
    var lastRequest: PhotoSearchRequest? = null
    var searchResult: PhotoSearchResult? = null
    var sheetRequest: PhotoSheetRequest? = null

    override suspend fun buildSheet(request: PhotoSheetRequest): PhotoSheetResult {
        calls++
        sheetRequest = request
        val entries = request.photoIds.mapIndexed { i, id -> PhotoSheetEntry(i + 1, id) }
        return PhotoSheetResult(byteArrayOf(3, 4), 80, 60, entries, emptyList(), 0)
    }

    override fun getState(): PhotoSearchState {
        calls++
        return PhotoSearchState(searchSettings, subjectAvailability)
    }

    override suspend fun ensureReady(needsSubject: Boolean, needsText: Boolean): PhotoSearchState {
        calls++
        checks++
        assertEquals(true, needsSubject)
        assertEquals(false, needsText)
        return getState().copy(subjectAvailability = refreshedAvailability ?: subjectAvailability)
    }

    override fun listKnownSubjects(): List<String> {
        calls++
        return listOf("Dog", "Cat", "Dog")
    }

    override suspend fun search(request: PhotoSearchRequest): PhotoSearchResult {
        calls++
        lastRequest = request
        return searchResult ?: PhotoIndexPlan.evaluateSearch(
            getShared().photos.map { it.toAccessiblePhoto() }, emptyMap(), null, null, request.sinceMs, request.untilMs, request.limit, 1, 1,
        )
    }

    override suspend fun findPhoto(id: String, connectionId: String): AccessiblePhoto? {
        calls++
        val shared = getShared()
        return shared.findPhoto(id)?.toAccessiblePhoto() ?: folderPhoto.takeIf {
            it.id == id && PhotoIndexPlan.isPhotoAccessible(it, shared, connectionId)
        }
    }

    override suspend fun render(photo: AccessiblePhoto, maxPx: Int): RenderedPhoto? {
        calls++
        assertEquals(2048, maxPx)
        return RenderedPhoto(byteArrayOf(1, 2), 40, 30).takeUnless { photo.id == "p2" }
    }
}
