package app.receptor.broker.apps

import app.receptor.broker.storage.Prefs
import kotlin.test.Test
import kotlin.test.assertEquals

class AppStandingTest {
    private val allowed = Prefs.AppRule(allowed = true, decidedAt = 1)
    private val declined = Prefs.AppRule(allowed = false, decidedAt = 1)

    @Test
    fun `an app stands by its rule until the owner hides it`() {
        assertEquals(AppStanding.ASKS, AppStanding.find(null, isHidden = false))
        assertEquals(AppStanding.ALLOWED, AppStanding.find(allowed, isHidden = false))
        assertEquals(AppStanding.DECLINED, AppStanding.find(declined, isHidden = false))
    }

    @Test
    fun `hiding wins over every rule`() {
        for (rule in listOf(null, allowed, declined)) assertEquals(AppStanding.HIDDEN, AppStanding.find(rule, isHidden = true))
    }
}
