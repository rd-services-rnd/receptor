package app.receptor.broker

import app.receptor.broker.abilities.Abilities
import app.receptor.broker.abilities.GrantFacts
import app.receptor.broker.health.HealthRecordTypes
import kotlin.test.Test
import receptor.core.features.Features
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import receptor.core.abilities.AbilityId
import receptor.core.abilities.AbilityStatus
import receptor.core.abilities.GrantKind
import receptor.core.abilities.GrantWalk
import receptor.core.abilities.GrantStep
import android.Manifest

class AbilityGrantPlanTest {
    private val installedShell = GrantFactsFixtures.facts(shell = GrantFactsFixtures.reportedNothing)
    private val missingShell = GrantFactsFixtures.facts(shell = GrantFacts.ShellFacts.NotInstalled)
    private val silentShell = GrantFactsFixtures.facts(shell = GrantFacts.ShellFacts.NoReportYet)
    @Test fun `without Code, photos and files needs nothing from Android`() {
        val files = setOf(AbilityId.FILES)
        val base = missingShell.copy(features = Features.BASE)
        assertTrue(AbilityId.FILES in Abilities.listAvailable(base))
        assertTrue(Abilities.planGrants(base, files).isEmpty())
        assertTrue(Abilities.listNeedingAccess(base, files).isEmpty())
        assertEquals(AbilityStatus.ON, Abilities.toStatus(base, isChosen = true, Abilities.get(AbilityId.FILES, Features.BASE)))
        assertEquals(listOf(GrantStep.INSTALL_SHELL), Abilities.planGrants(missingShell, files))
    }

    @Test fun `a request asks Android for what is missing first, and for nothing once it is there`() {
        val asked = setOf(AbilityId.USAGE)
        assertEquals(GrantKind.USAGE_ACCESS, Abilities.findStepBeforeUse(installedShell, asked)?.kind)
        assertEquals(asked, Abilities.listUnusable(installedShell, asked))
        val allowed = GrantFactsFixtures.facts(specialAccessOn = setOf(Abilities.Special.USAGE))
        assertEquals(null, Abilities.findStepBeforeUse(allowed, asked))
        assertEquals(emptySet(), Abilities.listUnusable(allowed, asked))
    }

    @Test fun `an agent that can only read asks Android only for reading`() {
        val asked = setOf(AbilityId.CONTACTS)
        val reading = listOf(Manifest.permission.READ_CONTACTS, Manifest.permission.READ_CALENDAR)
        assertEquals(GrantStep(GrantKind.RUNTIME_PERMISSIONS, reading), Abilities.findStepBeforeUse(missingShell, asked, canChange = false))
        val changing = listOf(Manifest.permission.WRITE_CONTACTS, Manifest.permission.WRITE_CALENDAR)
        assertEquals(GrantStep(GrantKind.RUNTIME_PERMISSIONS, reading + changing), Abilities.findStepBeforeUse(missingShell, asked))
        val readable = missingShell.copy(permissionsHeld = reading.toSet())
        assertEquals(null, Abilities.findStepBeforeUse(readable, asked, canChange = false))
    }

    @Test fun `an agent that can only read asks Health Connect only for reading`() {
        val step = Abilities.findStepBeforeUse(missingShell, setOf(AbilityId.HEALTH), canChange = false)
        assertEquals(GrantKind.HEALTH_CONNECT, step?.kind)
        assertEquals(HealthRecordTypes.readPermissions(), step?.permissions?.toSet())
        assertTrue(HealthRecordTypes.isReadingOnly(step?.permissions.orEmpty()))
        assertFalse(HealthRecordTypes.isReadingOnly(HealthRecordTypes.requestedPermissions().toList()))
        assertFalse(HealthRecordTypes.isReadingOnly(emptyList()))
    }

    @Test fun `a request for photos and files never asks Android, because the owner picks them`() {
        for (facts in listOf(missingShell, installedShell, silentShell)) assertEquals(null, Abilities.findStepBeforeUse(facts, setOf(AbilityId.FILES)))
    }

    private val everyAbility = AbilityId.entries.toSet()

    @Test
    fun `allowing a part asks for that part's own permissions`() {
        val location = Abilities.get(AbilityId.LOCATION, Features.BASE)
        assertEquals(
            GrantStep(GrantKind.RUNTIME_PERMISSIONS, listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)),
            Abilities.toStep(location.parts[0], installedShell),
        )
        assertEquals(1, location.parts.size)
        assertTrue(Abilities.planGrants(installedShell, setOf(AbilityId.LOCATION)).none { it.kind == GrantKind.BACKGROUND_LOCATION })
        val files = Abilities.get(AbilityId.FILES, GrantFactsFixtures.withCode)
        assertEquals(GrantStep(GrantKind.SHELL_PERMISSIONS, listOf(Manifest.permission.READ_MEDIA_AUDIO)), Abilities.toStep(files.parts[1], installedShell))
        assertEquals(GrantStep(GrantKind.SHELL_ALL_FILES), Abilities.toStep(files.parts[2], installedShell))
    }

    @Test
    fun `allowing a Shell part while the Shell is not installed asks to install it`() {
        val files = Abilities.get(AbilityId.FILES, GrantFactsFixtures.withCode)
        files.parts.forEach { assertEquals(GrantStep.INSTALL_SHELL, Abilities.toStep(it, missingShell)) }
        val contacts = Abilities.get(AbilityId.CONTACTS, Features.BASE)
        assertEquals(GrantKind.RUNTIME_PERMISSIONS, Abilities.toStep(contacts.parts[0], missingShell).kind)
    }

    @Test
    fun `the plan for every ability with nothing granted is one batch then the rest, all files left out`() {
        val plan = Abilities.planGrants(installedShell, everyAbility)
        assertEquals(
            listOf(
                GrantKind.RUNTIME_PERMISSIONS, GrantKind.HEALTH_CONNECT, GrantKind.SHELL_PERMISSIONS,
                GrantKind.NOTIFICATION_ACCESS, GrantKind.USAGE_ACCESS,
            ),
            plan.map { it.kind },
        )
        assertEquals(
            Abilities.listFor(Features.BASE).flatMap { it.parts }.filter { !it.shell && it.special == null }.flatMap { it.permissions }.distinct(),
            plan.first().permissions,
        )
    }

    @Test
    fun `the plan has one install step in place of the Shell steps while the Shell is not installed`() {
        assertEquals(
            listOf(
                GrantKind.RUNTIME_PERMISSIONS, GrantKind.HEALTH_CONNECT, GrantKind.INSTALL_SHELL,
                GrantKind.NOTIFICATION_ACCESS, GrantKind.USAGE_ACCESS,
            ),
            Abilities.planGrants(missingShell, everyAbility).map { it.kind },
        )
    }

    @Test
    fun `the plan has no Shell step while an installed Shell has not reported`() {
        assertEquals(
            listOf(
                GrantKind.RUNTIME_PERMISSIONS, GrantKind.HEALTH_CONNECT,
                GrantKind.NOTIFICATION_ACCESS, GrantKind.USAGE_ACCESS,
            ),
            Abilities.planGrants(silentShell, everyAbility).map { it.kind },
        )
    }

    @Test
    fun `the plan leaves out abilities the owner has not chosen`() {
        assertEquals(emptyList(), Abilities.planGrants(missingShell, emptySet()))
        assertEquals(listOf(GrantKind.INSTALL_SHELL), Abilities.planGrants(missingShell, setOf(AbilityId.FILES)).map { it.kind })
    }

    @Test
    fun `the walk is not all set while an installed Shell has not reported, though the plan has no step`() {
        val chosen = setOf(AbilityId.FILES)
        assertEquals(emptyList(), Abilities.planGrants(silentShell, chosen))
        val statuses = Abilities.listChosenStatuses(silentShell, chosen)
        assertEquals(listOf(AbilityStatus.CHECKING_ACCESS), statuses)
        assertFalse(GrantWalk.isAllSet(statuses))
    }

    @Test
    fun `the walk is not all set while an ability is only partly on`() {
        val facts = GrantFactsFixtures.facts(shell = GrantFactsFixtures.reportedEverything, permissionsHeld = setOf(Manifest.permission.READ_CONTACTS))
        val statuses = Abilities.listChosenStatuses(facts, setOf(AbilityId.CONTACTS))
        assertEquals(listOf(AbilityStatus.PARTLY_ON), statuses)
        assertFalse(GrantWalk.isAllSet(statuses))
    }

    @Test
    fun `Photos and files is on and all set once photos, videos and music are allowed, without All files`() {
        val facts = GrantFactsFixtures.facts(shell = GrantFacts.ShellFacts.Reported(hasMedia = true, hasAudio = true, hasAllFiles = false))
        val chosen = setOf(AbilityId.FILES)
        val statuses = Abilities.listChosenStatuses(facts, chosen)
        assertEquals(listOf(AbilityStatus.ON), statuses)
        assertTrue(GrantWalk.isAllSet(statuses))
        assertEquals(emptyList(), Abilities.planGrants(facts, chosen))
    }

    @Test
    fun `Photos and files with only All files allowed is partly on and still asks for photos, videos and music`() {
        val facts = GrantFactsFixtures.facts(shell = GrantFacts.ShellFacts.Reported(hasMedia = false, hasAudio = false, hasAllFiles = true))
        val chosen = setOf(AbilityId.FILES)
        assertEquals(listOf(AbilityStatus.PARTLY_ON), Abilities.listChosenStatuses(facts, chosen))
        assertEquals(listOf(GrantKind.SHELL_PERMISSIONS), Abilities.planGrants(facts, chosen).map { it.kind })
    }

    @Test
    fun `the walk is all set once every chosen ability has the access it needs`() {
        val facts = GrantFactsFixtures.facts(
            shell = GrantFactsFixtures.reportedEverything,
            specialAccessOn = setOf(Abilities.Special.NOTIFICATION_ACCESS),
        )
        val chosen = setOf(AbilityId.NOTIFICATIONS, AbilityId.FILES)
        assertEquals(emptyList(), Abilities.planGrants(facts, chosen))
        val statuses = Abilities.listChosenStatuses(facts, chosen)
        assertEquals(listOf(AbilityStatus.ON, AbilityStatus.ON), statuses)
        assertTrue(GrantWalk.isAllSet(statuses))
    }

    @Test
    fun `the chosen statuses leave out abilities the owner did not choose`() {
        assertEquals(emptyList(), Abilities.listChosenStatuses(missingShell, emptySet()))
        assertEquals(listOf(AbilityStatus.NEEDS_ACCESS), Abilities.listChosenStatuses(missingShell, setOf(AbilityId.FILES)))
    }
}
