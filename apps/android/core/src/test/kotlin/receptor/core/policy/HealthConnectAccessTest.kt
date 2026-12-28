package receptor.core.policy

import receptor.core.cli.Reason
import receptor.core.cli.Reasons
import receptor.core.policy.HealthConnectAccess.Node
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class HealthConnectAccessTest {
    private val en = listOf("en")
    private val firstPage = listOf(
        Node("health connect", 300), Node("app permissions", 900), Node("data and access", 1100), Node("manage data", 1300),
    )
    private val entries = listOf(Node("exercise", 300), Node("entries", 660), Node("today", 855), Node("running • 32m", 1068))

    @Test fun dataPagesWork() {
        assertNull(HealthConnectAccess.findRefusal(entries, listOf("running • 32m"), en))
        assertNull(HealthConnectAccess.findRefusal(entries, listOf("delete data"), en))
    }

    @Test fun notEnglishMeansNothingIsTappable() {
        val r = HealthConnectAccess.findRefusal(entries, listOf("running • 32m"), listOf("de"))
        assertEquals(HealthConnectAccess.Refusal.NotEnglish, r)
        assertNotNull(HealthConnectAccess.findRefusal(entries, null, listOf("fr"), isTap = false))
        assertNotNull(HealthConnectAccess.findRefusal(entries, listOf("x"), emptyList()))
    }

    @Test fun firstPageAllowsOnlyDataAndAccess() {
        assertNull(HealthConnectAccess.findRefusal(firstPage, listOf("data and access"), en))
        assertNotNull(HealthConnectAccess.findRefusal(firstPage, listOf("app permissions"), en))

        assertNotNull(HealthConnectAccess.findRefusal(firstPage, listOf("health sharing"), en))

        val untitled = firstPage.drop(1) + Node("recent access", 660) + Node("see all recent access", 1146)
        assertNotNull(HealthConnectAccess.findRefusal(untitled, listOf("see all recent access"), en))
        assertNull(HealthConnectAccess.findRefusal(untitled, listOf("data and access"), en))

        assertNull(HealthConnectAccess.findRefusal(firstPage, null, en, isTap = false))
    }

    @Test fun deleteAllInAnyFormIsRefused() {
        assertNotNull(HealthConnectAccess.findRefusal(entries, listOf("delete all exercise data"), en))
        assertNotNull(HealthConnectAccess.findRefusal(entries, listOf("delete all data"), en))
        assertNotNull(HealthConnectAccess.findRefusal(entries, listOf("button", "delete all"), en))
    }

    @Test fun permissionPagesAreRefused() {
        assertNotNull(HealthConnectAccess.findRefusal(listOf(Node("app permissions", 300), Node("fitbit", 900)), listOf("fitbit"), en))
        assertNotNull(HealthConnectAccess.findRefusal(listOf(Node("fitbit", 300), Node("allow all", 900)), listOf("steps"), en))
        assertNotNull(HealthConnectAccess.findRefusal(listOf(Node("fitbit", 300), Node("", 900, isSwitch = true)), listOf("steps"), en))
    }

    @Test fun anUnreadableTapIsRefused() {
        assertNotNull(HealthConnectAccess.findRefusal(entries, null, en))
    }

    @Test fun blockedIdsDontDependOnWords() {
        assertNotNull(HealthConnectAccess.findRefusal(entries, listOf("datenquellen"), en, targetIds = listOf("menu_data_sources")))
    }

    @Test fun `each refusal tells the agent why and what to do instead`() {
        assertFailure(
            HealthConnectAccess.findRefusal(entries, listOf("x"), listOf("de")),
            "Agents can't act in Health Connect unless the phone is set to English.",
            "Read health data with `receptor health read`. To work in Health Connect's screens, Sam can set the phone to English.",
        )
        assertFailure(
            HealthConnectAccess.findRefusal(firstPage, listOf("app permissions"), en),
            "On Health Connect's first page agents can only open Data and access. Agents can never press that, whatever Sam says.",
            "Work on its data pages (Data and access, a kind of data, its entries). Ask Sam to change apps' access themselves.",
        )
    }

    private fun assertFailure(refusal: HealthConnectAccess.Refusal?, message: String, fix: String) {
        val actual = assertNotNull(refusal).toFailure("Sam")
        val expected = Reasons.fail(Reason.NEVER, message, fix)
        assertEquals(expected.message, actual.message)
        assertEquals(expected.reason, actual.reason)
        assertEquals(expected.hint, actual.hint)
    }
}
