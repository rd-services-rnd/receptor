package app.receptor.broker

import app.receptor.broker.activity.SharedFileLines
import receptor.core.audit.AuditAction
import receptor.core.shared.PhotoSearchSwitch
import kotlin.test.Test
import kotlin.test.assertEquals

class PhotoSearchLinesTest {
    private fun text(id: Int, args: List<Any>): String = StringsXml.getText(id).format(*args.toTypedArray())

    @Test fun activityNamesTheSearchThatChanged() {
        val subject = PhotoSearchSwitch.SUBJECT.auditName
        val textSearch = PhotoSearchSwitch.TEXT.auditName
        assertEquals("Turned on photo subject search", SharedFileLines.findPhotoSearchLine(AuditAction.PHOTOS_SEARCH_ON, subject, ::text))
        assertEquals("Turned off photo subject search", SharedFileLines.findPhotoSearchLine(AuditAction.PHOTOS_SEARCH_OFF, subject, ::text))
        assertEquals("Turned on photo text search", SharedFileLines.findPhotoSearchLine(AuditAction.PHOTOS_SEARCH_ON, textSearch, ::text))
        assertEquals("Turned off photo text search", SharedFileLines.findPhotoSearchLine(AuditAction.PHOTOS_SEARCH_OFF, textSearch, ::text))
    }

    @Test fun activityShowsWhenTheIndexWasCleared() {
        assertEquals("Cleared the photo search index", SharedFileLines.findPhotoSearchLine(AuditAction.PHOTOS_INDEX_CLEAR, "", ::text))
    }

    @Test fun theSwitchesDistinguishSubjectsFromText() {
        assertEquals("Search photos by subject", StringsXml.getText(R.string.files_photo_search_subject))
        assertEquals("Search text in photos", StringsXml.getText(R.string.files_photo_search_text))
    }

    @Test fun theConfirmationExplainsWhatGoogleReceives() {
        assertEquals(
            "Google's ML Kit looks through your photos on this phone, using Google Play services. Your photos and the results aren't sent to Google. " +
                "ML Kit does send Google technical details, such as your phone model, IDs for this phone and this installation, how it's used and how fast it runs.",
            StringsXml.getText(R.string.files_photo_search_confirm),
        )
    }

    @Test fun searchRowsExplainModelAvailability() {
        assertEquals("Getting ready", StringsXml.getText(R.string.files_photo_search_getting_ready))
        assertEquals("Your phone couldn't download what it needs. It will try again later.", StringsXml.getText(R.string.files_photo_search_download_failed))
        assertEquals("Needs Google Play services", StringsXml.getText(R.string.files_photo_search_needs_play))
    }

    @Test fun failedDeletionExplainsTheRetry() {
        assertEquals("Couldn't delete saved search data yet; Receptor will try again.", StringsXml.getText(R.string.files_photo_search_delete_failed))
    }

    @Test fun clearingExplainsRebuildingOnlyWhenSearchIsOn() {
        assertEquals(
            "Deletes 12 MB of saved search data. Receptor builds it again while photo search is on.",
            text(R.string.files_photo_search_clear_rebuilds, listOf("12 MB")),
        )
        assertEquals("Deletes 12 MB of saved search data.", text(R.string.files_photo_search_clear_body, listOf("12 MB")))
    }
}
