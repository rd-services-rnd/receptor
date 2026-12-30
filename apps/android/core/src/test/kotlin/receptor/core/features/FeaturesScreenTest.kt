package receptor.core.features

import receptor.core.events.EventKind
import receptor.core.policy.AgentMode
import receptor.core.policy.RiskyAbilityId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FeaturesScreenTest {
    private val every = Features(Feature.entries.toSet())

    @Test fun theBaseAppHasNoFeatureAtAll() {
        Feature.entries.forEach { assertFalse(Features.BASE.has(it)) }
    }

    @Test fun `the base omits events provided by modules`() {
        val places = setOf(EventKind.GEOFENCE_ENTER, EventKind.GEOFENCE_EXIT, EventKind.LOCATION)
        val base = EventKind.entries - EventKind.SMS_RECEIVED - EventKind.APP_FOREGROUND - places
        assertEquals(base, Features.BASE.listEventKinds())
        assertEquals(base.toSet() + places, Features(setOf(Feature.PLACES)).listEventKinds().toSet())
        assertEquals(EventKind.entries, every.listEventKinds())
    }

    @Test fun cameraIsTheOnlyRiskySwitchInTheBaseAlone() {
        assertEquals(RiskyAbilityId.entries, every.listRiskyAbilities())
        assertEquals(listOf(RiskyAbilityId.CAMERA), Features.BASE.listRiskyAbilities())
    }

    @Test fun riskyAbilitiesComeOnlyWithScreenControl() {
        assertEquals(RiskyAbilityId.entries.toSet(), Features(setOf(Feature.SCREEN_CONTROL)).widestSettings.riskyAbilities)
        assertTrue(Features(setOf(Feature.SCREEN_CONTROL)).canAgentsUseRiskyAbilities)
        val withoutScreen = Features(setOf(Feature.CODE, Feature.TEXT_MESSAGES, Feature.PIN_UNLOCK))
        assertEquals(emptySet(), withoutScreen.widestSettings.riskyAbilities)
        assertFalse(withoutScreen.canAgentsUseRiskyAbilities)
    }

    @Test fun eachRiskyAbilityThatActsOnScreenNeedsScreenControl() {
        assertEquals(
            mapOf(
                Feature.SCREEN_CONTROL to listOf(RiskyAbilityId.PASSWORDS, RiskyAbilityId.SETTINGS, RiskyAbilityId.PERMISSIONS, RiskyAbilityId.SELF_SCREENS, RiskyAbilityId.SELF_APPROVE),
                Feature.PIN_UNLOCK to listOf(RiskyAbilityId.UNLOCK_PIN),
            ),
            RiskyAbilityId.entries.filter { it.feature != null }.groupBy { it.feature!! },
        )
    }

    @Test fun theBaseAppDescribesItsModesWithoutApps() {
        assertEquals(
            listOf("Can read shared data, can't make changes", "Can make changes, but asks before sending", "Asks you before every step"),
            Features.BASE.listOffered(AgentMode.SHOWN_FIRST + AgentMode.MORE).map(Features.BASE::toSubtitle),
        )
        assertEquals(AgentMode.CAREFUL.subtitle, every.toSubtitle(AgentMode.CAREFUL))
    }
}
