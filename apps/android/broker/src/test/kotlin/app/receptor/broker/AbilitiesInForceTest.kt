package app.receptor.broker

import app.receptor.broker.GrantFactsFixtures.facts
import app.receptor.broker.abilities.Abilities
import app.receptor.broker.abilities.AbilityGroup
import app.receptor.broker.ui.screens.SetupAbility
import app.receptor.broker.ui.screens.listSharedAbilities
import receptor.core.abilities.AbilityId
import receptor.core.abilities.AbilityStatus
import receptor.core.abilities.GrantKind
import receptor.core.abilities.NextGrant
import receptor.core.features.Feature
import receptor.core.features.Features
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AbilitiesInForceTest {
    private val withScreen = Features(setOf(Feature.SCREEN_CONTROL))
    private val baseOrder = listOf(
        AbilityId.NOTIFICATIONS, AbilityId.MESSAGES, AbilityId.CONTACTS, AbilityId.FILES,
        AbilityId.LOCATION, AbilityId.HEALTH, AbilityId.USAGE, AbilityId.SENSORS, AbilityId.AGENT_NOTIFICATIONS, AbilityId.CAMERA, AbilityId.PLAYBACK,
    )
    private val screenOrder = listOf(
        AbilityId.NOTIFICATIONS, AbilityId.SCREEN, AbilityId.MESSAGES, AbilityId.CONTACTS, AbilityId.FILES,
        AbilityId.LOCATION, AbilityId.HEALTH, AbilityId.USAGE, AbilityId.SENSORS, AbilityId.AGENT_NOTIFICATIONS, AbilityId.CAMERA, AbilityId.PLAYBACK,
    )

    @Test
    fun `the owner sees the screen ability only while the screen feature is in force`() {
        assertEquals(baseOrder, Abilities.listOwnerOrder(Features.BASE).map { it.id })
        assertEquals(screenOrder, Abilities.listOwnerOrder(withScreen).map { it.id })
    }

    @Test
    fun `the owner order holds every ability when every feature is in force`() {
        val everything = Features(Feature.entries.toSet())
        assertEquals(AbilityId.entries.toSet(), Abilities.listOwnerOrder(everything).map { it.id }.toSet())
        assertEquals(AbilityId.entries.size, Abilities.listOwnerOrder(everything).size)
    }

    @Test
    fun `the groups keep the owner order and leave out abilities that are not in force`() {
        val groups = Abilities.toGroups(Abilities.listFor(Features.BASE))
        assertEquals(baseOrder, groups.values.flatten().map { it.id })
        assertEquals(listOf(AbilityId.NOTIFICATIONS, AbilityId.MESSAGES), groups.getValue(AbilityGroup.APPS_AND_MESSAGES).map { it.id })
        assertEquals(setOf(AbilityGroup.PERSONAL_DATA), Abilities.toGroups(listOf(Abilities.get(AbilityId.HEALTH, Features.BASE))).keys)
    }

    @Test
    fun `looking up an ability that is not in force finds nothing and still names it for a record`() {
        assertNull(Abilities.find(AbilityId.SCREEN, Features.BASE))
        assertNull(Abilities.find("screen", Features.BASE))
        assertEquals("Screen", Abilities.getName(AbilityId.SCREEN, Features.BASE))
        assertEquals(AbilityId.SCREEN, Abilities.find("screen", withScreen)?.id)
        assertEquals("Screen", Abilities.getName(AbilityId.SCREEN, withScreen))
    }

    @Test
    fun `an ability that is not in force has no next grant and is not available`() {
        val baseFacts = facts(features = Features.BASE)
        assertEquals(NextGrant.Complete, Abilities.findNextGrant(baseFacts, AbilityId.SCREEN))
        assertFalse(AbilityId.SCREEN in Abilities.listAvailable(baseFacts))
        assertTrue(AbilityId.SCREEN in Abilities.listAvailable(facts(features = withScreen)))
    }

    @Test
    fun `agents read the screen ability in the status line only while it is in force`() {
        val chosen = setOf(AbilityId.SCREEN, AbilityId.NOTIFICATIONS)
        assertFalse("screen" in Abilities.toAgentLine(facts(features = Features.BASE), chosen))
        val line = Abilities.toAgentLine(facts(features = withScreen, specialAccessOn = setOf(Abilities.Special.ACCESSIBILITY)), chosen)
        assertTrue("notifications needs access, screen on," in line, line)
    }

    @Test
    fun `a chosen screen ability needs access and plans its Android step when its feature is in force`() {
        val chosen = setOf(AbilityId.SCREEN)
        val base = facts(features = Features.BASE)
        val screen = facts(features = withScreen)
        assertEquals(emptyList(), Abilities.listNeedingAccess(base, chosen).map { it.id })
        assertEquals(listOf(AbilityId.SCREEN), Abilities.listNeedingAccess(screen, chosen).map { it.id })
        assertEquals(emptyList(), Abilities.planGrants(base, chosen).map { it.kind })
        assertEquals(listOf(GrantKind.ACCESSIBILITY), Abilities.planGrants(screen, chosen).map { it.kind })
    }

    @Test
    fun `the screen ability is usable once chosen and allowed in Android`() {
        val allowed = facts(features = withScreen, specialAccessOn = setOf(Abilities.Special.ACCESSIBILITY))
        assertEquals(listOf(AbilityId.SCREEN), Abilities.listUsable(allowed, setOf(AbilityId.SCREEN)).map { it.id })
        assertEquals(
            AbilityStatus.ON,
            Abilities.toStatus(allowed, isChosen = true, Abilities.get(AbilityId.SCREEN, withScreen)),
        )
    }

    @Test
    fun `the owner's stored choice for the screen applies again when the feature returns`() {
        val stored = setOf(AbilityId.SCREEN, AbilityId.FILES)
        assertEquals(setOf(AbilityId.FILES), Abilities.listChosen(Features.BASE) { it in stored })
        assertEquals(stored, Abilities.listChosen(withScreen) { it in stored })
        assertEquals(setOf(AbilityId.FILES), Abilities.listChosen(Features.BASE) { it in stored })
        assertEquals(stored, Abilities.listChosen(withScreen) { it in stored })
    }

    @Test
    fun `only abilities with a restricted settings page offer its guidance, the screen one when in force`() {
        assertEquals(
            setOf(AbilityId.NOTIFICATIONS, AbilityId.SCREEN, AbilityId.USAGE, AbilityId.PLAYBACK),
            AbilityId.entries.filter { Abilities.hasRestrictedPart(it, withScreen) }.toSet(),
        )
        assertNull(Abilities.findRestrictedPart(Features.BASE, GrantKind.ACCESSIBILITY))
        assertNotNull(Abilities.findRestrictedPart(withScreen, GrantKind.ACCESSIBILITY))
    }

    @Test
    fun `setup and sign-in list the screen ability only while it is in force`() {
        val shown = SetupAbility.listShown(withScreen, showsMore = true).map { it.id }
        assertEquals(screenOrder, shown)
        assertEquals(baseOrder, SetupAbility.listShown(Features.BASE, showsMore = true).map { it.id })
        val shared = setOf(AbilityId.SCREEN, AbilityId.CONTACTS)
        assertEquals(listOf(AbilityId.CONTACTS), listSharedAbilities(Features.BASE, shared).map { it.id })
        assertEquals(listOf(AbilityId.SCREEN, AbilityId.CONTACTS), listSharedAbilities(withScreen, shared).map { it.id })
    }
}
