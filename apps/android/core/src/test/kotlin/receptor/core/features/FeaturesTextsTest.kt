package receptor.core.features

import receptor.core.cli.ContentSource
import receptor.core.events.EventKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FeaturesTextsTest {
    private val withTexts = Features(setOf(Feature.TEXT_MESSAGES))

    @Test fun theBaseAppHasNoTextMessages() {
        assertFalse(Features.BASE.has(Feature.TEXT_MESSAGES))
    }

    @Test fun featuresHoldTextMessagesWhenGivenThem() {
        assertTrue(withTexts.has(Feature.TEXT_MESSAGES))
    }

    @Test fun somethingThatNeedsNoFeatureIsAlwaysPresent() {
        assertTrue(Features.BASE.has(null))
        assertTrue(withTexts.has(null))
    }

    @Test fun onlyTheTextEventNeedsTextMessages() {
        assertEquals(listOf(EventKind.SMS_RECEIVED), EventKind.entries.filter { it.feature == Feature.TEXT_MESSAGES })
    }

    @Test fun textMessageUrisNeedTextMessages() {
        listOf("content://sms/inbox", "content://mms/part", "content://mms-sms/conversations").forEach {
            assertEquals(Feature.TEXT_MESSAGES, ContentSource.of(it).feature)
        }
        listOf("content://com.android.contacts/contacts", "content://com.android.calendar/events", "content://media/external/images/media").forEach {
            assertEquals(null, ContentSource.of(it).feature)
        }
    }
}
