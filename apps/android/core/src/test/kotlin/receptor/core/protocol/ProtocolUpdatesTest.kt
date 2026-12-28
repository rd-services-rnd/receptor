package receptor.core.protocol

import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import receptor.core.update.UpdateFeedEntry
import receptor.core.update.UpdateFeedResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ProtocolUpdatesTest {
    private val updates = ProtocolRelay.getSection("updates")

    private fun number(key: String) = updates.getValue(key).jsonPrimitive.long

    @Test fun theFeedIsReadFromExactlyTheFieldsInTheProtocolFile() {
        assertEquals(ProtocolRelay.listTexts(updates.getValue("feedFields")).toSet(), UpdateFeedEntry.FIELDS)
        assertEquals(UpdateFeedEntry.APK_FIELDS, ProtocolRelay.listTexts(updates.getValue("sandboxApkFields")).toSet())
    }

    @Test fun theFeedLimitsAreThoseInTheProtocolFile() {
        assertEquals(number("maxBuild"), UpdateFeedEntry.MAX_BUILD)
        assertEquals(number("maxApkBytes"), UpdateFeedEntry.MAX_APK_BYTES)
        assertEquals(number("maxNotes"), UpdateFeedEntry.MAX_NOTES.toLong())
        assertEquals(number("maxNoteChars"), UpdateFeedEntry.MAX_NOTE_CHARS.toLong())
    }

    @Test fun theFeedPathAndTheMissingFeedErrorAreThoseInTheProtocolFile() {
        assertTrue("GET" to UpdateFeedResult.LATEST_PATH in ProtocolRelay.listCalls(updates.getValue("phoneCalls")))
        assertEquals(updates.getValue("noFeedError").jsonPrimitive.content, UpdateFeedResult.NO_FEED_ERROR)
    }
}
