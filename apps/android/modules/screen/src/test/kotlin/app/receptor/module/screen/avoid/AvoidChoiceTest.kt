package app.receptor.module.screen.avoid

import app.receptor.uikit.apps.AppChoice
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AvoidChoiceTest {
    private val none = SavedAvoidList.None(isUnreadable = false)
    private val saved = SavedAvoidList.Saved(setOf("a.bank", "a.removed"))

    @Test fun `the first list can be saved with nothing chosen and later ones only when they changed`() {
        assertTrue(AvoidChoice(none, emptySet()).canSave)
        assertTrue(AvoidChoice(SavedAvoidList.None(isUnreadable = true), emptySet()).canSave)
        assertFalse(AvoidChoice(saved, saved.packages).canSave)
        assertTrue(AvoidChoice(saved, emptySet()).canSave)
        assertFalse(AvoidChoice(SavedAvoidList.Saved(emptySet()), emptySet()).canSave)
    }

    @Test fun `an app that was removed from the phone stays on the list`() {
        val choice = AvoidChoice(saved, saved.packages)
        assertEquals(setOf("a.bank", "a.removed", "a.mail"), choice.toggle("a.mail", isAvoided = true))
        assertEquals(setOf("a.removed"), choice.toggle("a.bank", isAvoided = false))
        assertEquals(1, AvoidableApps(listOf(AppChoice("a.bank", "Bank")), saved).missingCount)
    }

    @Test fun `apps are grouped by the saved list and not by the ticks`() {
        val apps = AvoidableApps(listOf(AppChoice("a.bank", "Bank"), AppChoice("a.mail", "Mail")), saved)
        assertEquals(listOf("a.bank"), apps.avoided.map { it.choice.packageName })
        assertEquals(listOf("a.mail"), apps.others.map { it.choice.packageName })
    }

    @Test fun `a list that can't be read is not an empty list`() {
        assertEquals(SavedAvoidList.None(isUnreadable = true), SavedAvoidList.from(Result.failure(ClassCastException())))
        assertEquals(none, SavedAvoidList.from(Result.success(null)))
        assertEquals(SavedAvoidList.Saved(emptySet()), SavedAvoidList.from(Result.success(emptySet())))
    }

    @Test fun `pause notices are offered after the first save and later only when Android may ask again`() {
        assertTrue(shouldOfferPauseNotices(isAllowed = false, wasFirstSave = true, canExplainAgain = false))
        assertTrue(shouldOfferPauseNotices(isAllowed = false, wasFirstSave = false, canExplainAgain = true))
        assertFalse(shouldOfferPauseNotices(isAllowed = false, wasFirstSave = false, canExplainAgain = false))
        assertFalse(shouldOfferPauseNotices(isAllowed = true, wasFirstSave = true, canExplainAgain = true))
    }
}
