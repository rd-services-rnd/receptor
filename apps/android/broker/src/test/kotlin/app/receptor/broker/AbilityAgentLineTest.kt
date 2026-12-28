package app.receptor.broker

import android.Manifest
import app.receptor.broker.GrantFactsFixtures.facts
import app.receptor.broker.abilities.Abilities
import app.receptor.broker.abilities.GrantFacts
import kotlin.test.Test
import kotlin.test.assertEquals
import receptor.core.abilities.AbilityId

class AbilityAgentLineTest {
    @Test
    fun `agents read every ability as off when the owner chose none, whatever Android grants`() {
        val everythingGranted = facts(
            shell = GrantFactsFixtures.reportedEverything,
            health = GrantFactsFixtures.healthAllowed,
            specialAccessOn = Abilities.Special.entries.toSet(),
            permissionsHeld = GrantFactsFixtures.locationPermissions,
        )
        assertEquals(
            "notifications off, health off, location off, calls off, contacts and calendar off, photos and files off, app usage off, sensors and devices off, agent notifications off, camera off, playback off",
            Abilities.toAgentLine(everythingGranted, emptySet()),
        )
    }

    @Test
    fun `agents read what each chosen ability can do now`() {
        val facts = facts(
            shell = GrantFacts.ShellFacts.NotInstalled,
            health = GrantFactsFixtures.healthMissing,
            specialAccessOn = setOf(Abilities.Special.NOTIFICATION_ACCESS),
            permissionsHeld = GrantFactsFixtures.locationPermissions + Manifest.permission.READ_CALENDAR,
        )
        val chosen = setOf(
            AbilityId.NOTIFICATIONS, AbilityId.SCREEN, AbilityId.HEALTH, AbilityId.LOCATION, AbilityId.CONTACTS, AbilityId.FILES, AbilityId.USAGE,
        )
        assertEquals(
            "notifications on, health not on this phone, location on, calls off, " +
                "contacts and calendar partly on, photos and files needs access, app usage needs access, sensors and devices off, agent notifications off, camera off, playback off",
            Abilities.toAgentLine(facts, chosen),
        )
    }

    @Test
    fun `agents read Photos and files as checking access while an installed Shell has not reported`() {
        val installedSilent = facts(shell = GrantFacts.ShellFacts.NoReportYet)
        assertEquals(
            "photos and files checking access",
            Abilities.toAgentLine(installedSilent, setOf(AbilityId.FILES)).split(", ").first { it.startsWith("photos and files") },
        )
    }
}
