package app.receptor.broker.ui.screens

import app.receptor.broker.StringsXml
import receptor.core.abilities.GrantKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RestrictedStepsTest {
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
                    "If you trust Receptor, open App info, tap the three dots and choose Allow restricted settings.",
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

    @Test
    fun `the guide shows one step at a time and starts at App info once the switch was tried`() {
        assertEquals(RestrictedPlace.WARNING, RestrictedPlace.start(wasTried = false))
        assertEquals(RestrictedPlace.APP_INFO, RestrictedPlace.start(wasTried = true))
        assertEquals(RestrictedPlace.entries, generateSequence(RestrictedPlace.WARNING) { it.next() }.toList())
        assertEquals(RestrictedPlace.entries.reversed(), generateSequence(RestrictedPlace.TURN_ON) { it.previous() }.toList())
    }
}
