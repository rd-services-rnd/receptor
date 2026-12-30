package app.receptor.broker.ui.screens

import app.receptor.broker.abilities.Abilities
import app.receptor.broker.abilities.GrantFacts
import app.receptor.broker.GrantFactsFixtures
import app.receptor.broker.StringsXml
import receptor.core.abilities.AbilityId
import receptor.core.abilities.GrantKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SetupShareStateTest {
    private fun statusTextOf(id: AbilityId, facts: GrantFacts): String =
        StringsXml.getText(toSharedStatusText(Abilities.toStatus(facts, true, Abilities.get(id, GrantFactsFixtures.withCode))))

    @Test
    fun `a shared ability says whether Android allows it`() {
        val nothing = GrantFactsFixtures.nothingGranted
        val notificationsOn = GrantFactsFixtures.facts(specialAccessOn = setOf(Abilities.Special.NOTIFICATION_ACCESS))
        val noReport = GrantFactsFixtures.facts(shell = GrantFacts.ShellFacts.NoReportYet)
        val withoutAllFiles = GrantFactsFixtures.facts(shell = GrantFacts.ShellFacts.Reported(hasMedia = true, hasAudio = true, hasAllFiles = false))
        assertEquals("Allowed", statusTextOf(AbilityId.NOTIFICATIONS, notificationsOn))
        assertEquals("Not allowed", statusTextOf(AbilityId.NOTIFICATIONS, nothing))
        assertEquals("Not allowed", statusTextOf(AbilityId.HEALTH, nothing))
        assertEquals("Checking access", statusTextOf(AbilityId.FILES, noReport))
        assertEquals("Allowed", statusTextOf(AbilityId.FILES, withoutAllFiles))
        assertEquals("Not on this phone", statusTextOf(AbilityId.HEALTH, GrantFactsFixtures.facts(health = GrantFactsFixtures.healthMissing)))
    }

    @Test
    fun `accessibility opens only the active provider and notification access always opens the broker`() {
        val broker = AccessApp("base", "Receptor")
        val provider = AccessApp("provider", "Receptor Screen")
        val target = requireNotNull(findAccessApp(GrantKind.ACCESSIBILITY, broker) { provider })
        val steps = buildRestrictedStepSpecs("Accessibility", target, false) { id, args ->
            StringsXml.getText(id).format(*args.toTypedArray())
        }
        assertEquals("provider", steps.single { it.appInfoPackage != null }.appInfoPackage)
        assertEquals(broker, findAccessApp(GrantKind.NOTIFICATION_ACCESS, broker) { error("Unexpected lookup") })
        assertEquals(broker, findAccessApp(GrantKind.USAGE_ACCESS, broker) { error("Unexpected lookup") })
        assertNull(findAccessApp(GrantKind.ACCESSIBILITY, broker) { null })
    }

    @Test
    fun `restricted access steps guide the owner in Android order and mark step 3 done once granted`() {
        val getText: (Int, List<Any>) -> String = { id, args -> StringsXml.getText(id).format(*args.toTypedArray()) }
        val pending = buildRestrictedStepSpecs("Notification access", AccessApp("base", "Receptor"), isGranted = false, getText = getText)
        assertEquals(
            listOf(
                RestrictedStepSpec(
                    "Open Notification access and tap Receptor. If Android says \"Restricted setting\", tap OK.",
                    "Open",
                    isDone = false,
                    appInfoPackage = null,
                ),
                RestrictedStepSpec(
                    "In App info, tap ⋮, then Allow restricted settings.",
                    "App info",
                    isDone = false,
                    appInfoPackage = "base",
                ),
                RestrictedStepSpec(
                    "Go back to Notification access and turn Receptor on.",
                    "Open",
                    isDone = false,
                    appInfoPackage = null,
                ),
            ),
            pending,
        )

        val granted = buildRestrictedStepSpecs("Accessibility", AccessApp("provider", "Receptor Screen"), isGranted = true, getText = getText)
        assertEquals("Open Accessibility and tap Receptor Screen. If Android says \"Restricted setting\", tap OK.", granted.first().text)
        assertEquals("Go back to Accessibility and turn Receptor Screen on.", granted.last().text)
        assertTrue(granted[2].isDone)
        assertNull(granted[2].action)
    }
}
