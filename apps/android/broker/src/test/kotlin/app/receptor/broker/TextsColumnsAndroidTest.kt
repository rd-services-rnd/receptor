package app.receptor.broker

import android.provider.Telephony.Sms
import receptor.core.modules.texts.TextsColumns
import kotlin.test.Test
import kotlin.test.assertEquals

class TextsColumnsAndroidTest {
    @Test fun `the message columns are the ones Android keeps for a text`() {
        assertEquals(
            listOf(
                Sms._ID, Sms.THREAD_ID, Sms.ADDRESS, Sms.PERSON, Sms.DATE, Sms.DATE_SENT, Sms.PROTOCOL, Sms.READ, Sms.STATUS, Sms.TYPE,
                Sms.REPLY_PATH_PRESENT, Sms.SUBJECT, Sms.BODY, Sms.SERVICE_CENTER, Sms.LOCKED, Sms.SUBSCRIPTION_ID, Sms.ERROR_CODE,
                Sms.CREATOR, Sms.SEEN,
            ),
            TextsColumns.messages,
        )
    }

    @Test fun `the conversation columns are the ones Android keeps for a thread`() {
        assertEquals(
            listOf(Sms.Conversations.THREAD_ID, Sms.Conversations.MESSAGE_COUNT, Sms.Conversations.SNIPPET),
            TextsColumns.conversations,
        )
    }
}
