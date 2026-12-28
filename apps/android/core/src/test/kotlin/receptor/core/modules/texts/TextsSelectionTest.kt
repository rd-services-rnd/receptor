package receptor.core.modules.texts

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TextsSelectionTest {
    @Test fun filtersOnWhoWhenAndStateAreAllowed() {
        for (selection in listOf(
            "date > ?", "address = '+61 400 000 000' AND read = 0", "thread_id IN (1, 2) or not (type = 1)",
            "address LIKE '%body%' ESCAPE '!'", "address = 'O''Brien'", "date between 1 and 2", "person IS NOT NULL",
        )) assertTrue(TextsSelection.avoidsMessageText(selection), selection)
    }

    @Test fun anOrderByAMessagesWordsIsFound() {
        assertTrue(TextsSelection.ordersByMessageText("date DESC, Body"))
        assertFalse(TextsSelection.ordersByMessageText("date DESC, address"))
    }

    @Test fun aFilterThatCouldTestAMessagesWordsIsRefused() {
        for (selection in listOf(
            "body LIKE '%4%'", "BODY = 'x'", "substr(body, 1, 1) = '4'", "\"body\" = 'x'", "[body] = 'x'", "`body` = 'x'", "subject = 'x'", "snippet = 'x'",
            "exists (select * from sms)", "1) union select 1 --", "_id in (select 1)", "address = 'a' /* ' */ or body = 'b'",
            "sms_fts match '4'", "address = 'unclosed", "length(address) > 1", "date > :x", "rowid = 1",
        )) assertFalse(TextsSelection.avoidsMessageText(selection), selection)
    }
}
