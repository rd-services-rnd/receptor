package app.receptor.broker.shared

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import receptor.core.cli.Reason
import receptor.core.shared.PhotoLabel
import receptor.core.shared.PhotoSearchAvailability.FAILED
import receptor.core.shared.PhotoSearchAvailability.PREPARING
import receptor.core.shared.PhotoSearchAvailability.READY
import receptor.core.shared.PhotoSearchAvailability.UNAVAILABLE
import receptor.core.shared.PhotoSearchRequest
import receptor.core.shared.PhotoSearchSettings
import receptor.core.shared.PhotoSearchSwitch
import receptor.core.shared.SharedPhoto
import receptor.core.shared.toAccessiblePhoto
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

internal class PhotoSearchIndexTest : PhotoSearchFixture() {
    @Test fun disabledSearchesRefuseButDatesAndSubjectsNeedNoAnalysis() = runBlocking {
        settings = PhotoSearchSettings()
        runPhotos("search", "--subject", "Cat", refusal = Reason.ABILITY_OFF)
        runPhotos("search", "--text", "word", refusal = Reason.ABILITY_OFF)
        assertEquals("""{"subject":"Cat"}""", runPhotos("subjects").out.toString().trim())
        val dates = runPhotos("search")
        assertEquals(listOf(first.id), dates.ids())
        assertEquals("Note: subject and text search are off on this phone, so these are filtered by date only. " +
            "To see what's in recent ones, look through numbered sheets with --sheet. " +
            "To search all of them, the owner can turn search on in Receptor.\n", dates.err.toString())
        assertEquals(emptyList(), calls)
    }

    @Test fun pendingDownloadsRefuseUntilTheModelIsReady() = runBlocking {
        settings = PhotoSearchSettings(isSubjectOn = true)
        for (status in listOf(PREPARING, FAILED)) {
            availability[PhotoSearchSwitch.SUBJECT] = status
            val result = runPhotos("search", "--subject", "Cat", refusal = Reason.UNAVAILABLE)
            assertContains(result.err.toString(), if (status == FAILED) "This phone couldn't download what it needs for photo search."
                else "Photo subject search is still getting ready on this phone.")
            assertTrue(result.out.isEmpty())
            assertEquals(status == PREPARING, index.indexInBackground { true })
            assertTrue(calls.isEmpty())
        }
        availability[PhotoSearchSwitch.SUBJECT] = READY
        assertEquals(listOf(first.id), runPhotos("search", "--subject", "Cat").ids())
        assertEquals(List(4) { PhotoSearchSwitch.SUBJECT }, checked)
    }

    @Test fun missingPlayServicesDisablesSavedSearchesWithoutRescheduling() = runBlocking {
        for (switch in PhotoSearchSwitch.entries) availability[switch] = UNAVAILABLE
        assertEquals("photo subject search: off, photo text search: off", index.getState().toStatusLine())
        val result = runPhotos("search", "--text", "word", refusal = Reason.UNAVAILABLE)
        assertContains(result.err.toString(), "Photo text search isn't available on this phone.")
        assertFalse("can turn" in result.err)
        assertTrue(checked.isEmpty())
        assertFalse(index.indexInBackground { true })
        assertTrue(calls.isEmpty())
    }

    @Test fun losingAModelDuringAnalysisStopsTheSearchWithoutMarkingPhotosUnreadable() = runBlocking {
        photos = listOf(first, photo(2))
        duringAnalysis = { availability[PhotoSearchSwitch.SUBJECT] = PREPARING }
        failure = PhotoAnalysisOutcome.TemporaryFailure
        val result = runPhotos("search", "--subject", "Cat", refusal = Reason.UNAVAILABLE)
        assertContains(result.err.toString(), "still getting ready")
        assertTrue(result.out.isEmpty())
        assertEquals(1, calls.size)
        assertTrue(storage.rows.isEmpty())
    }

    @Test fun enablingSubjectsOnlyPreparesTheSubjectModel() = runBlocking {
        settings = PhotoSearchSettings(isSubjectOn = true)
        index.onSwitchChanged(PhotoSearchSwitch.SUBJECT, true)
        assertEquals(listOf(PhotoSearchSwitch.SUBJECT), prepared)
        settings = PhotoSearchSettings()
        index.onSwitchChanged(PhotoSearchSwitch.SUBJECT, false)
        assertEquals(listOf(PhotoSearchSwitch.SUBJECT), reset)
    }

    @Test fun backgroundWorkIndexesOnlyReadyModels() = runBlocking {
        availability[PhotoSearchSwitch.TEXT] = PREPARING
        assertTrue(index.indexInBackground { true })
        val row = storage.rows.getValue(first.id)
        assertEquals(listOf(PhotoLabel("Cat", 0.9f)), row.labels)
        assertNull(row.recognizedText)
        availability[PhotoSearchSwitch.TEXT] = FAILED
        assertFalse(index.indexInBackground { true })
    }

    @Test fun removingOneAgentKeepsTheOtherAgentsSearchAndCopy() = runBlocking {
        assertFalse(index.indexInBackground { true })
        shared = shared.withoutConnection("a")
        assertEquals(emptyList(), runPhotos("search", "--subject", "Cat").ids())
        runPhotos("get", first.id, refusal = Reason.NOT_FOUND)
        assertEquals(listOf(first.id), runPhotos("search", "--subject", "Cat", agent = "b").ids())
        assertEquals(listOf(first.id), runPhotos("get", first.id, agent = "b").ids())
        assertEquals(listOf(first.id), calls)
    }

    @Test fun revokedAccessDuringAnalysisHidesTheResult() = runBlocking {
        duringAnalysis = { shared = shared.withoutConnection("a") }
        assertEquals(emptyList(), runPhotos("search", "--subject", "Cat").ids())
    }

    @Test fun codesAreHiddenBeforeMatchingAndShowingSnippets() = runBlocking {
        assertEquals(emptyList(), runPhotos("search", "--text", "482910").ids())
        val result = runPhotos("search", "--text", "verification")
        assertEquals(listOf(first.id), result.ids())
        assertContains(result.out.toString(), "Your verification code is [code hidden]")
        assertFalse("482910" in result.out)
    }

    @Test fun foregroundSearchLeavesTimeForReturningResults() = runBlocking {
        createIndex(searchBudgetMs = 15_000).search(PhotoSearchRequest("a", "Cat", null, null, null, 10))
        assertEquals(listOf(14_000L), analysisTimeoutsMs)
    }

    @Test fun foregroundSearchStopsWaitingForSlowAnalysisAndReportsCoverage() = runTest {
        duringAnalysis = { delay(200) }
        val result = runPhotos("search", "--subject", "Cat")
        assertTrue(result.ids().isEmpty())
        assertEquals("Note: 0 of 1 photos searched so far. To see what's in recent ones, look through numbered sheets with --sheet.\n", result.err.toString())
        assertTrue(storage.rows.isEmpty())
    }

    @Test fun eachAnalysisGetsTheRemainingSearchBudget() = runTest {
        photos = listOf(first, photo(2))
        duringAnalysis = { nowMs += 2 }
        runPhotos("search", "--subject", "Cat")
        assertEquals(listOf(5L, 3L), analysisTimeoutsMs)
    }

    @Test fun theBudgetReturnsCompletedMatchesAndExactCoverage() = runTest {
        photos = listOf(first, photo(3), photo(2))
        duringAnalysis = { nowMs += 6 }
        val result = runPhotos("search", "--subject", "Cat")
        assertEquals(listOf(photo(3).id), result.ids())
        assertEquals("Note: 1 of 3 photos searched so far. To see what's in recent ones, look through numbered sheets with --sheet.\n", result.err.toString())
    }

    @Test fun corruptStoredLabelsAreRebuiltBeforeMatching() = runBlocking {
        storage.corrupt = true
        assertEquals(listOf(first.id), runPhotos("search", "--subject", "Cat").ids())
        assertEquals(listOf("Photo index was corrupt or unknown version and rebuilt"), storage.failures)
        assertEquals(listOf(first.id), calls)
    }

    @Test fun backgroundIndexChangesNotifyOnlyAfterWritesOrDeletions() = runBlocking {
        index.indexInBackground { true }
        assertEquals(1, indexChanges)
        index.indexInBackground { true }
        assertEquals(1, indexChanges)
        photos = emptyList()
        index.indexInBackground { true }
        assertEquals(2, indexChanges)
    }

    @Test fun missingPhotosArePrunedAndNeverReturned() = runBlocking {
        for (background in listOf(false, true)) {
            photos = listOf(first)
            index.indexInBackground { true }
            assertTrue(first.id in storage.rows)
            photos = emptyList()
            if (background) index.indexInBackground { true } else index.pruneRemoved()
            assertTrue(storage.rows.isEmpty())
            assertEquals(emptyList(), runPhotos("search").ids())
        }
    }

    @Test fun backgroundPrunesDeletedPhotosEvenWhenTheModelCannotDownload() = runBlocking {
        settings = PhotoSearchSettings(isSubjectOn = true)
        index.indexInBackground { true }
        assertTrue(first.id in storage.rows)
        photos = emptyList()
        availability[PhotoSearchSwitch.SUBJECT] = FAILED
        assertFalse(index.indexInBackground { true })
        assertTrue(storage.rows.isEmpty())
        assertEquals(2, indexChanges)
    }

    @Test fun separateSearchesPreserveEachOtherUntilDisabled() = runBlocking {
        runPhotos("search", "--subject", "Cat")
        runPhotos("search", "--text", "verification")
        assertEquals(listOf(PhotoLabel("Cat", 0.9f)), storage.rows.getValue(first.id).labels)
        settings = PhotoSearchSettings(isTextOn = true)
        index.onSwitchChanged(PhotoSearchSwitch.SUBJECT, false)
        assertEquals(0, closeCount)
        val row = storage.rows.getValue(first.id)
        assertNull(row.labels)
        assertEquals(0, row.labellerVersion)
        assertEquals("Your verification code is 482910", row.recognizedText)
        settings = PhotoSearchSettings()
        index.onSwitchChanged(PhotoSearchSwitch.TEXT, false)
        assertEquals(1, closeCount)
        assertEquals(0L, index.indexSizeBytes())
    }

    @Test fun replacingAPhotoDiscardsTextFromTheOldImage() = runBlocking {
        runPhotos("search", "--text", "verification")
        photos = listOf(first.copy(modifiedMs = 9000L))
        runPhotos("search", "--subject", "Cat")
        val row = storage.rows.getValue(first.id)
        assertNull(row.recognizedText)
        assertEquals(0, row.textVersion)
        assertEquals(9000L, row.modifiedMs)
    }

    @Test fun clearingDuringAnalysisDiscardsThePendingWrite() = runBlocking {
        duringAnalysis = { index.clearAll() }
        assertEquals(emptyList(), runPhotos("search", "--subject", "Cat").ids())
        assertTrue(storage.rows.isEmpty())
    }

    @Test fun backgroundWorkYieldsToAnActiveSearch() = runBlocking {
        duringAnalysis = {
            duringAnalysis = {}
            assertTrue(index.indexInBackground { true })
        }
        assertEquals(listOf(first.id), runPhotos("search", "--subject", "Cat").ids())
        assertEquals(listOf(first.id), calls)
    }

    @Test fun disablingTextDuringAnalysisPreventsWritingItBack() = runBlocking {
        duringAnalysis = {
            settings = PhotoSearchSettings(isSubjectOn = true)
            index.onSwitchChanged(PhotoSearchSwitch.TEXT, false)
        }
        assertEquals(emptyList(), runPhotos("search", "--text", "verification").ids())
        assertTrue(storage.rows.isEmpty())
    }

    @Test fun backgroundWorkSkipsDisabledSearchesAndYieldsBetweenPhotos() = runBlocking {
        settings = PhotoSearchSettings()
        assertFalse(index.indexInBackground { true })
        settings = PhotoSearchSettings(true, true)
        photos = listOf(first, photo(3), photo(2))
        assertTrue(index.indexInBackground { false })
        assertTrue(calls.isEmpty())
        assertTrue(index.indexInBackground { calls.isEmpty() })
        assertEquals(1, indexChanges)
        assertEquals(listOf(photo(3).id), calls)
        assertFalse(index.indexInBackground { true })
        assertEquals(listOf(photo(3).id, photo(2).id, first.id), calls)
        assertTrue(storage.rows.values.all { it.labels != null && it.recognizedText != null })
    }

    @Test fun unreadableFoldersKeepRowsAndWarnAboutMissingPhotos() = runBlocking {
        index.indexInBackground { true }
        photos = emptyList()
        unreadableFolders = setOf(folder.id)
        index.pruneRemoved()
        index.indexInBackground { true }
        assertEquals(folder.id, storage.rows.getValue(first.id).folderItemId)
        val result = runPhotos("search", "--subject", "Cat")
        assertEquals(emptyList(), result.ids())
        assertEquals("Note: part of a shared folder couldn't be read, so some photos may be missing.\n", result.err.toString())
    }

    @Test fun permanentSearchFailuresStayUnreadableAcrossSearchesAndBackgroundRuns() = runBlocking {
        failure = PhotoAnalysisOutcome.PermanentFailure
        runPhotos("search", "--subject", "Cat")
        assertTrue(storage.rows.getValue(first.id).isUnreadable)
        runPhotos("search", "--subject", "Cat")
        assertFalse(index.indexInBackground { true })
        assertEquals(listOf(first.id), calls)
    }

    @Test fun permanentFailuresFinishAndRetryOnlyChangedPhotos() = runBlocking {
        settings = PhotoSearchSettings(isSubjectOn = true)
        photos = listOf(first, photo(2), photo(3))
        failure = PhotoAnalysisOutcome.PermanentFailure
        assertFalse(index.indexInBackground { true })
        assertEquals(3, storage.rows.size)
        assertTrue(storage.rows.values.all { it.isUnreadable && it.folderItemId == folder.id && it.labels == null })
        assertEquals("Note: 3 photos couldn't be read.\n", runPhotos("search", "--subject", "Cat").err.toString())
        assertFalse(index.indexInBackground { true })
        assertEquals(3, calls.size)
        photos = listOf(first.copy(sizeBytes = 20), photo(2).copy(modifiedMs = 7000), photo(3))
        assertEquals("Note: 3 photos couldn't be read.\n", runPhotos("search", "--subject", "Cat").err.toString())
        assertEquals(listOf(photo(2).id, first.id), calls.drop(3))
    }

    @Test fun temporaryFailuresLeaveWorkForTheNextSearchAndJob() = runBlocking {
        failure = PhotoAnalysisOutcome.TemporaryFailure
        repeat(2) {
            assertEquals("Note: 0 of 1 photos searched so far. To see what's in recent ones, look through numbered sheets with --sheet.\n", runPhotos("search", "--subject", "Cat").err.toString())
        }
        assertTrue(index.indexInBackground { true })
        assertTrue(storage.rows.isEmpty())
        assertEquals(List(3) { first.id }, calls)
    }

    @Test fun backgroundAnalysisReadsCaptureTimeBeforeFallingBackToModificationTime() = runBlocking {
        captureMs = 500L
        index.indexInBackground { true }
        assertEquals(500L, storage.rows.getValue(first.id).takenAtMs)
    }

    @Test fun laterModificationsDoNotHideEarlierCapturesOrUnfinishedWork() = runTest {
        fun time(day: String) = java.time.Instant.parse("2025-${day}T00:00:00Z").toEpochMilli()
        photos = listOf(first.copy(modifiedMs = time("12-01")), photo(2).copy(modifiedMs = time("12-02")),
            photo(3).copy(modifiedMs = time("10-31")))
        captureMs = time("11-15")
        duringAnalysis = { nowMs += 6 }
        val result = runPhotos("search", "--subject", "Cat", "--since", "2025-11-01T00:00", "--until", "2025-11-30T23:59")
        assertEquals(listOf(photo(2).id), result.ids())
        assertEquals("Note: 1 of 2 photos searched so far. To see what's in recent ones, look through numbered sheets with --sheet.\n", result.err.toString())
    }

    @Test fun cachedFolderUrisAvoidWalksUnlessStaleAndRespectRevocation() = runBlocking {
        index.indexInBackground { true }
        assertEquals(listOf(first.id), runPhotos("get", first.id).ids())
        assertEquals(listOf(first.uri), verified)
        assertEquals(0, walks)
        shared = shared.withoutConnection("a")
        runPhotos("get", first.id, refusal = Reason.NOT_FOUND)
        assertEquals(listOf(first.uri), verified)
        assertEquals(0, walks)
        photos = listOf(first.copy(uri = "moved"))
        assertEquals(listOf(first.id), runPhotos("get", first.id, agent = "b").ids())
        assertEquals(listOf(first.uri, first.uri), verified)
        assertEquals(1, walks)
    }

    @Test fun pickedAndFolderCopiesAreIndexedAndReturnedOnce() = runBlocking {
        val pick = SharedPhoto("p", "picked", 40, 30, 1000)
        shared = shared.copy(photos = listOf(pick))
        photos = listOf(first.copy(contentHash = "same"), pick.toAccessiblePhoto().copy(sizeBytes = 10, contentHash = "same"))
        assertFalse(index.indexInBackground { true })
        assertEquals(listOf(pick.id), runPhotos("search", "--subject", "Cat").ids())
        assertEquals(listOf(pick.id), calls)
    }

    private fun shareSameSizePhotos() {
        val pick = SharedPhoto("p", "picked", 40, 30, 2000)
        shared = shared.copy(photos = listOf(pick))
        photos = listOf(pick.toAccessiblePhoto().copy(sizeBytes = 10), first)
    }

    @Test fun indexedSearchStoresAndReusesHashesAcrossSources() = runBlocking {
        shareSameSizePhotos()
        val ids = listOf("p", first.id)
        assertEquals(ids, runPhotos("search", "--subject", "Cat").ids())
        assertEquals(ids, hashCalls.map { it.first })
        assertEquals("picked", storage.rows.getValue("p").contentHash)
        assertEquals(first.uri, storage.rows.getValue(first.id).contentHash)
        hashCalls.clear()
        assertEquals(ids, runPhotos("search", "--subject", "Cat").ids())
        assertTrue(hashCalls.isEmpty())
    }

    @Test fun hashingUsesTheRemainingSearchBudgetAndStopsAnalysisAtTheDeadline() = runBlocking {
        shareSameSizePhotos()
        hashDurationMs = 5
        assertTrue(runPhotos("search", "--subject", "Cat").ids().isEmpty())
        assertEquals(listOf("p" to 5L), hashCalls)
        assertTrue(calls.isEmpty())
    }
}
