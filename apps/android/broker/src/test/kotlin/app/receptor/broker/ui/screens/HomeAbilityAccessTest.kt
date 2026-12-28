package app.receptor.broker.ui.screens

import android.Manifest
import app.receptor.broker.abilities.Abilities
import app.receptor.broker.abilities.GrantFacts
import app.receptor.broker.GrantFactsFixtures
import app.receptor.broker.R
import app.receptor.broker.StringsXml
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import receptor.core.abilities.AbilityId

class HomeAbilityAccessTest {
    private val chosen = setOf(AbilityId.NOTIFICATIONS, AbilityId.HEALTH, AbilityId.LOCATION, AbilityId.MESSAGES, AbilityId.CONTACTS, AbilityId.FILES)

    private val facts = GrantFactsFixtures.facts(
        shell = GrantFacts.ShellFacts.NoReportYet,
        health = GrantFactsFixtures.healthMissing,
        permissionsHeld = GrantFactsFixtures.locationPermissions + setOf(
            Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS, Manifest.permission.SEND_SMS,
        ) + GrantFactsFixtures.phonePermissions,
    )

    @Test
    fun `an ability the owner chose that Android has not granted is the only kind Home lists`() {
        assertEquals(
            listOf(AbilityId.NOTIFICATIONS, AbilityId.CONTACTS),
            Abilities.listNeedingAccess(facts, chosen).map { it.id },
        )
    }

    @Test
    fun `Photos and files is listed on Home when the Shell is not installed`() {
        val withoutShell = facts.copy(shell = GrantFacts.ShellFacts.NotInstalled)
        assertEquals(
            listOf(AbilityId.NOTIFICATIONS, AbilityId.CONTACTS, AbilityId.FILES),
            Abilities.listNeedingAccess(withoutShell, chosen).map { it.id },
        )
    }

    @Test
    fun `Photos and files is not listed while an installed Shell has not reported`() {
        val installedSilent = facts.copy(shell = GrantFacts.ShellFacts.NoReportYet)
        assertEquals(
            listOf(AbilityId.NOTIFICATIONS, AbilityId.CONTACTS),
            Abilities.listNeedingAccess(installedSilent, chosen).map { it.id },
        )
    }

    @Test
    fun `an ability the owner did not choose is never listed whatever Android lacks`() {
        assertEquals(emptyList(), Abilities.listNeedingAccess(facts, emptySet()).map { it.id })
    }

    @Test
    fun `an ability that is partly on is not listed as needing access`() {
        assertEquals(emptyList(), Abilities.listNeedingAccess(facts, setOf(AbilityId.LOCATION)).map { it.id })
    }

    @Test
    fun `the update notification and Settings name the abilities Home lists`() {
        assertEquals(listOf("Notifications", "Contacts and calendar"), Abilities.listNeedingAccess(facts, chosen).map { it.name })
    }

    @Test
    fun `Settings counts as still holding access only the abilities that are on`() {
        assertEquals(
            listOf(AbilityId.LOCATION, AbilityId.MESSAGES),
            Abilities.listUsable(facts, chosen).map { it.id },
        )
    }

    @Test
    fun `Home says an ability needs Android access and offers Allow`() {
        assertEquals("Android access is off for %1\$s", StringsXml.getText(R.string.home_ability_needs_access))
        assertEquals("Allow", StringsXml.getText(R.string.abilities_allow))
    }

    @Test
    fun `no text says Android turned an ability off`() {
        assertTrue(StringsXml.texts.values.none { it.contains("Android turned off") }, StringsXml.texts.filterValues { it.contains("Android turned off") }.keys.toString())
    }
}
