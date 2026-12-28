package app.receptor.broker.shared

import android.app.job.JobInfo
import kotlinx.coroutines.runBlocking
import receptor.core.cli.Reason
import receptor.core.shared.PhotoIndexDeletion
import receptor.core.shared.PhotoSearchCoverage
import receptor.core.shared.PhotoSearchRequest
import receptor.core.shared.PhotoSearchSettings
import receptor.core.shared.PhotoSearchSwitch
import receptor.core.shared.SharedItem
import receptor.core.shared.SharedPhoto
import receptor.core.shared.toAccessiblePhoto
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

internal class PhotoIndexDeletionTest : PhotoSearchFixture() {
    private val subject = PhotoSearchRequest("a", "Cat", null, null, null, 10)
    private val text = subject.copy(subject = null, text = "verification")

    @Test fun clearRecordsTheAuditedRequestBeforeDeletionAndSchedulesAfterFailure() = runBlocking {
        val events = mutableListOf<String>()
        val cleared = clearPhotoIndexWithAudit(
            recordPendingClear = { events += "record" },
            clearIndex = { events += "clear"; false },
            afterAttempt = { events += "schedule" },
        )
        assertFalse(cleared)
        assertEquals(listOf("record", "clear", "schedule"), events)
    }

    @Test fun disconnectPrunesOnlyFoldersThatLostTheirLastAgent() = runBlocking {
        val exclusive = SharedItem("other", "Other", true, "other-tree", listOf("a"))
        val other = photo(2, exclusive)
        val pick = SharedPhoto("p", "picked", 40, 30, 3000)
        shared = shared.copy(items = listOf(exclusive, folder), photos = listOf(pick))
        photos = listOf(other, first, pick.toAccessiblePhoto())
        index.indexInBackground { true }
        assertEquals(setOf(other.id, first.id, pick.id), storage.rows.keys)

        shared = shared.withoutConnection("a")
        index.pruneRemoved()
        assertEquals(setOf(first.id, pick.id), storage.rows.keys)
    }

    @Test fun onlyIndexingWithoutPendingDeletionRequiresAnUnmeteredNetwork() {
        assertEquals(JobInfo.NETWORK_TYPE_UNMETERED, PhotoIndexJobService.requiredNetworkType(true, false))
        assertEquals(JobInfo.NETWORK_TYPE_NONE, PhotoIndexJobService.requiredNetworkType(true, true))
        assertEquals(JobInfo.NETWORK_TYPE_NONE, PhotoIndexJobService.requiredNetworkType(false, true))
        assertEquals(JobInfo.NETWORK_TYPE_NONE, PhotoIndexJobService.requiredNetworkType(false, false))
    }

    @Test fun meteredNetworkAllowsDeletionWithSearchOff() = runBlocking {
        index.indexInBackground { true }
        assertTrue(first.id in storage.rows)
        settings = PhotoSearchSettings()
        pendingDeletion = PhotoIndexDeletion.ALL
        assertFalse(index.indexInBackground(shouldContinue = { true }, allowIndexing = { false }))
        assertEquals(PhotoIndexDeletion.NONE, pendingDeletion)
        assertTrue(storage.rows.isEmpty())
    }

    @Test fun meteredNetworkDefersDiscoveryAndAnalysisAfterDeletionWithSearchOn() = runBlocking {
        pendingDeletion = PhotoIndexDeletion.ALL
        assertTrue(index.indexInBackground(shouldContinue = { true }, allowIndexing = { false }))
        assertEquals(PhotoIndexDeletion.NONE, pendingDeletion)
        assertEquals(0, discoveries)
        assertTrue(checked.isEmpty())
        assertTrue(calls.isEmpty())
    }

    private suspend fun failSwitchOff(remaining: PhotoSearchSettings) {
        index.indexInBackground { true }
        settings = remaining
        storage.failDeletes = true
        assertFalse(index.onSwitchChanged(PhotoSearchSwitch.SUBJECT, false))
        assertEquals(listOf("Photo index deletion failed"), loggedFailures)
        assertTrue(index.hasPendingDeletion())
        assertTrue(storage.rows.getValue(first.id).labels.orEmpty().isNotEmpty())
    }

    @Test fun failedSubjectRemovalLeavesOnlyTextSearchableEvenAfterEnablingAgain() = runBlocking {
        failSwitchOff(PhotoSearchSettings(isTextOn = true))
        assertEquals(PhotoIndexDeletion.SUBJECT, pendingDeletion)
        runPhotos("search", "--subject", "Cat", refusal = Reason.ABILITY_OFF)
        assertEquals(listOf(first.id), runPhotos("search", "--text", "verification").ids())
        settings = PhotoSearchSettings(true, true)
        assertTrue(index.onSwitchChanged(PhotoSearchSwitch.SUBJECT, true))
        val result = index.search(subject)
        assertTrue(result.hits.isEmpty())
        assertEquals(PhotoSearchCoverage(0, 1), result.coverage)
        assertEquals(listOf(first.id), calls)
        assertEquals(first, index.findPhoto(first.id, "a"))
        assertEquals(1, walks)
        assertTrue(verified.isEmpty())
        storage.failDeletes = false
        val restarted = createIndex()
        assertEquals(first.id, restarted.search(text).hits.single().photo.id)
        assertEquals(PhotoIndexDeletion.NONE, pendingDeletion)
        val row = storage.rows.getValue(first.id)
        assertNull(row.labels)
        assertEquals(0, row.labellerVersion)
        assertEquals("Your verification code is 482910", row.recognizedText)
        assertEquals(listOf(first.id), calls)
        assertEquals(first.id, restarted.search(subject).hits.single().photo.id)
        assertEquals(2, calls.size)
    }

    @Test fun lastSwitchOffReschedulesUntilDeletionSucceedsAfterRestart() = runBlocking {
        failSwitchOff(PhotoSearchSettings())
        assertEquals(PhotoIndexDeletion.ALL, pendingDeletion)
        val restarted = createIndex()
        val reads = storage.reads
        assertTrue(restarted.indexInBackground { true })
        assertTrue(restarted.search(subject).hits.isEmpty())
        assertEquals(reads, storage.reads)
        assertTrue(restarted.hasPendingDeletion())
        storage.failDeletes = false
        assertFalse(restarted.indexInBackground { true })
        assertFalse(restarted.hasPendingDeletion())
        assertTrue(storage.rows.isEmpty())
    }

    @Test fun pendingTextCannotBeCopiedBackWhenSubjectsAreAdded() = runBlocking {
        index.search(text)
        settings = PhotoSearchSettings(isSubjectOn = true)
        storage.failDeletes = true
        assertFalse(index.onSwitchChanged(PhotoSearchSwitch.TEXT, false))
        assertEquals(PhotoIndexDeletion.TEXT, pendingDeletion)
        settings = PhotoSearchSettings(true, true)
        assertTrue(index.onSwitchChanged(PhotoSearchSwitch.TEXT, true))
        assertEquals(first.id, index.search(subject).hits.single().photo.id)
        val row = storage.rows.getValue(first.id)
        assertNull(row.recognizedText)
        assertEquals(0, row.textVersion)
        assertTrue(index.search(text).hits.isEmpty())
        assertEquals(2, calls.size)
        storage.failDeletes = false
        createIndex().pruneRemoved()
        assertEquals(PhotoIndexDeletion.NONE, pendingDeletion)
        assertTrue(storage.rows.getValue(first.id).labels.orEmpty().isNotEmpty())
    }

    @Test fun aFailedClearDuringAnalysisPreventsSavingTheResult() = runBlocking {
        storage.failDeletes = true
        duringAnalysis = { assertFalse(index.clearAll()) }
        assertTrue(index.search(subject).hits.isEmpty())
        assertTrue(storage.rows.isEmpty())
        assertEquals(PhotoIndexDeletion.ALL, pendingDeletion)
        assertEquals(listOf("Photo index deletion failed"), loggedFailures)
    }

    private suspend fun failClear() {
        index.indexInBackground { true }
        storage.failDeletes = true
        assertFalse(index.clearAll())
        assertEquals(listOf("Photo index deletion failed"), loggedFailures)
        assertEquals(PhotoIndexDeletion.ALL, pendingDeletion)
        assertTrue(storage.rows.isNotEmpty())
    }

    @Test fun startupRetriesFailedClearAndNotifiesOnlyAfterRemoval() = runBlocking {
        failClear()
        val restarted = createIndex()
        assertFalse(restarted.flushPendingDeletion())
        assertEquals(1, indexChanges)
        storage.failDeletes = false
        assertTrue(restarted.flushPendingDeletion())
        assertEquals(2, indexChanges)
        assertEquals(PhotoIndexDeletion.NONE, pendingDeletion)
        assertTrue(storage.rows.isEmpty())
    }

    @Test fun failedClearBlocksAllReadsUntilSearchCanRebuild() = runBlocking {
        failClear()
        val restarted = createIndex()
        val reads = storage.reads
        for (request in listOf(subject, text)) {
            val result = restarted.search(request)
            assertTrue(result.hits.isEmpty())
            assertEquals(PhotoSearchCoverage(0, 1), result.coverage)
        }
        assertEquals(reads, storage.reads)
        assertEquals(1, calls.size)
        storage.failDeletes = false
        assertEquals(first.id, restarted.search(subject).hits.single().photo.id)
        assertFalse(restarted.hasPendingDeletion())
        assertEquals(2, calls.size)
        assertNull(storage.rows.getValue(first.id).recognizedText)
    }

    @Test fun backgroundWorkRetriesClearBeforeIndexing() = runBlocking {
        failClear()
        val restarted = createIndex()
        assertTrue(restarted.indexInBackground { true })
        assertEquals(1, calls.size)
        storage.failDeletes = false
        assertFalse(restarted.indexInBackground { true })
        assertEquals(PhotoIndexDeletion.NONE, pendingDeletion)
        assertEquals(2, calls.size)
    }
}
