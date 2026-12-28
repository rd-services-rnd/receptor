package receptor.core.audit

import kotlin.test.Test
import kotlin.test.assertEquals

class AppRemovalTest {
    @Test fun clearingAnAllowedAppTakesItOffTheListAndClearingADeclinedOneAsksAgain() {
        assertEquals(AppRemoval.OFF_ALLOWED_LIST, AppRemoval.toAppRemoval(isAllowed = true))
        assertEquals(AppRemoval.ASK_AGAIN, AppRemoval.toAppRemoval(isAllowed = false))
    }

    @Test fun eachRemovalReadsBackFromTheOutcomeItRecords() {
        for (removal in AppRemoval.entries) assertEquals(removal, AppRemoval.toAppRemoval(removal.outcome))
    }

    @Test fun anOutcomeRecordedBeforeAskingAgainHadItsOwnReadsAsTakenOffTheList() {
        assertEquals(AppRemoval.OFF_ALLOWED_LIST, AppRemoval.toAppRemoval("ok"))
    }

    @Test fun theRecordedOutcomesKeepTheirBytes() {
        assertEquals(listOf("ok", "ask again"), AppRemoval.entries.map { it.outcome })
    }
}
