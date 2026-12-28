package receptor.core.cli

import kotlin.test.Test
import kotlin.test.assertEquals

class ContentSourceTest {
    @Test
    fun `each authority maps to one source with its trust`() {
        val cases = mapOf(
            "content://com.android.contacts/data/phones" to (ContentSource.CONTACTS to false),
            "content://contacts/people" to (ContentSource.CONTACTS to false),
            "content://icc/adn" to (ContentSource.CONTACTS to false),
            "content://com.android.simphonebook/elementary_files" to (ContentSource.CONTACTS to false),
            "content://com.android.calendar/events" to (ContentSource.CALENDAR to true),
            "content://call_log/calls" to (ContentSource.OTHER to false),
            "content://call_log.mail/calls" to (ContentSource.OTHER to true),
            "content://sms/inbox" to (ContentSource.MESSAGES to true),
            "content://mms/part" to (ContentSource.MESSAGES to true),
            "content://mms-sms/conversations" to (ContentSource.MESSAGES to true),
            "content://media/external/images/media" to (ContentSource.MEDIA to true),
            "content://com.example.email.provider/messages" to (ContentSource.OTHER to true),
            "content://settings/system" to (ContentSource.OTHER to false),
            "content:sms" to (ContentSource.OTHER to false),
        )
        assertEquals(cases, cases.mapValues { (uri, _) -> ContentSource.of(uri) to ContentSource.isUntrusted(uri) })
    }

    @Test
    fun `the authority ends where Android's does, is percent-decoded and loses its user id`() {
        val cases = mapOf(
            "content://sms?x=1" to "sms",
            "content://sms#frag" to "sms",
            "content://sms\\inbox" to "sms",
            "content://s%6Ds/inbox" to "sms",
            "content://0@sms/inbox" to "sms",
            "content://0%40sms/inbox" to "sms",
            "content://10@0@contacts/people" to "contacts",
            "content://contacts:80/x" to "contacts:80",
        )
        assertEquals(cases, cases.mapValues { ContentSource.toAuthority(it.key) })
    }

    @Test
    fun `a user id prefix reaches the same source as the bare authority`() {
        val cases = mapOf(
            "content://0@sms/inbox" to ContentSource.MESSAGES,
            "content://0@com.android.contacts/data/phones" to ContentSource.CONTACTS,
            "content://0@media/external/images/media" to ContentSource.MEDIA,
            "content://user@contacts/people" to ContentSource.CONTACTS,
        )
        assertEquals(cases, cases.mapValues { ContentSource.of(it.key) })
    }

    @Test
    fun `a malformed escape never names a known source`() {
        for (uri in listOf("content://s%6/inbox", "content://s%zz/inbox", "content://%/inbox", "content://sm%")) {
            assertEquals(ContentSource.OTHER, ContentSource.of(uri))
        }
    }
}
