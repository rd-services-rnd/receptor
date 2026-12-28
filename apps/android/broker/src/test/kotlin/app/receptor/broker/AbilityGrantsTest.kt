package app.receptor.broker

import android.Manifest
import app.receptor.broker.abilities.Abilities
import app.receptor.broker.abilities.GrantFacts
import app.receptor.broker.GrantFactsFixtures.facts
import app.receptor.broker.GrantFactsFixtures.nothingGranted
import kotlin.test.Test
import kotlin.test.assertEquals
import receptor.core.abilities.AbilityId
import receptor.core.abilities.AbilityStatus
import receptor.core.abilities.AskablePermissions
import receptor.core.abilities.PartGrant

class AbilityGrantsTest {
    private fun grantsOf(id: AbilityId, facts: GrantFacts) = Abilities.toGrants(facts, Abilities.get(id, GrantFactsFixtures.withCode))

    private fun statusOf(id: AbilityId, isChosen: Boolean, facts: GrantFacts) = Abilities.toStatus(facts, isChosen, Abilities.get(id, GrantFactsFixtures.withCode))

    @Test
    fun `every ability gets one grant for each of its parts`() {
        Abilities.listFor(GrantFactsFixtures.withCode).forEach { a ->
            assertEquals(a.parts.size, Abilities.toGrants(nothingGranted, a).size, a.name)
            assertEquals(a.parts.size, Abilities.toGrants(facts(specialAccessOn = Abilities.Special.entries.toSet()), a).size, a.name)
        }
    }

    @Test
    fun `notification access and usage access are granted when Android reports them on`() {
        val on = facts(specialAccessOn = setOf(Abilities.Special.NOTIFICATION_ACCESS, Abilities.Special.USAGE))
        listOf(AbilityId.NOTIFICATIONS, AbilityId.USAGE).forEach { id ->
            assertEquals(listOf(PartGrant.GRANTED), grantsOf(id, on), id.key)
            assertEquals(listOf(PartGrant.MISSING), grantsOf(id, nothingGranted), id.key)
        }
    }

    @Test
    fun `each special access is read on its own`() {
        val onlyUsage = facts(specialAccessOn = setOf(Abilities.Special.USAGE))
        assertEquals(listOf(PartGrant.GRANTED), grantsOf(AbilityId.USAGE, onlyUsage))
        assertEquals(listOf(PartGrant.MISSING), grantsOf(AbilityId.NOTIFICATIONS, onlyUsage))
    }

    @Test
    fun `health is granted only when Health Connect is here and the owner chose something in it`() {
        fun health(isAvailable: Boolean, chosen: Set<String>, held: Set<String>) =
            grantsOf(AbilityId.HEALTH, facts(health = GrantFacts.HealthFacts(isAvailable, chosen, held)))
        val steps = setOf(GrantFactsFixtures.healthSteps)
        assertEquals(listOf(PartGrant.GRANTED), health(isAvailable = true, chosen = steps, held = steps))
        assertEquals(listOf(PartGrant.MISSING), health(isAvailable = true, chosen = emptySet(), held = emptySet()))
        assertEquals(listOf(PartGrant.MISSING), health(isAvailable = false, chosen = steps, held = steps))
    }

    @Test
    fun `precise location needs only fine and coarse`() {
        val fineOnly = facts(permissionsHeld = setOf(Manifest.permission.ACCESS_FINE_LOCATION))
        assertEquals(listOf(PartGrant.MISSING), grantsOf(AbilityId.LOCATION, fineOnly))
        val precise = facts(permissionsHeld = GrantFactsFixtures.locationPermissions)
        assertEquals(listOf(PartGrant.GRANTED), grantsOf(AbilityId.LOCATION, precise))
        val always = facts(permissionsHeld = GrantFactsFixtures.locationPermissions + Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        assertEquals(listOf(PartGrant.GRANTED), grantsOf(AbilityId.LOCATION, always))
    }

    @Test
    fun `a part with several permissions is granted only when Android grants every one`() {
        val missingOne = facts(permissionsHeld = GrantFactsFixtures.phonePermissions - Manifest.permission.ANSWER_PHONE_CALLS)
        assertEquals(PartGrant.MISSING, grantsOf(AbilityId.MESSAGES, missingOne).last())
        val every = facts(permissionsHeld = GrantFactsFixtures.phonePermissions)
        assertEquals(PartGrant.GRANTED, grantsOf(AbilityId.MESSAGES, every).last())
    }

    @Test
    fun `the parts of one ability are granted independently`() {
        val calendarOnly = facts(permissionsHeld = setOf(Manifest.permission.READ_CALENDAR))
        assertEquals(listOf(PartGrant.MISSING, PartGrant.GRANTED, PartGrant.MISSING, PartGrant.MISSING), grantsOf(AbilityId.CONTACTS, calendarOnly))
        val sensors = facts(permissionsHeld = setOf(Manifest.permission.BODY_SENSORS))
        assertEquals(listOf(PartGrant.MISSING, PartGrant.GRANTED, PartGrant.MISSING), grantsOf(AbilityId.SENSORS, sensors))
    }

    @Test
    fun `parts the Shell holds follow what the Shell reported`() {
        val mediaOnly = facts(shell = GrantFacts.ShellFacts.Reported(hasMedia = true, hasAudio = false, hasAllFiles = false))
        assertEquals(listOf(PartGrant.GRANTED, PartGrant.MISSING, PartGrant.MISSING), grantsOf(AbilityId.FILES, mediaOnly))
        val audioOnly = facts(shell = GrantFacts.ShellFacts.Reported(hasMedia = false, hasAudio = true, hasAllFiles = false))
        assertEquals(listOf(PartGrant.MISSING, PartGrant.GRANTED, PartGrant.MISSING), grantsOf(AbilityId.FILES, audioOnly))
        val allFilesOnly = facts(shell = GrantFacts.ShellFacts.Reported(hasMedia = false, hasAudio = false, hasAllFiles = true))
        assertEquals(listOf(PartGrant.MISSING, PartGrant.MISSING, PartGrant.GRANTED), grantsOf(AbilityId.FILES, allFilesOnly))
        assertEquals(List(3) { PartGrant.GRANTED }, grantsOf(AbilityId.FILES, facts(shell = GrantFactsFixtures.reportedEverything)))
        assertEquals(List(3) { PartGrant.MISSING }, grantsOf(AbilityId.FILES, facts(shell = GrantFactsFixtures.reportedNothing)))
    }

    @Test
    fun `the Shell's parts ignore what Receptor itself holds`() {
        val receptorHoldsMedia = facts(permissionsHeld = setOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_AUDIO))
        assertEquals(List(3) { PartGrant.UNKNOWN }, grantsOf(AbilityId.FILES, receptorHoldsMedia))
    }

    @Test
    fun `an ability is on once the owner chose it and Android granted every part`() {
        val granted = facts(specialAccessOn = setOf(Abilities.Special.NOTIFICATION_ACCESS))
        assertEquals(AbilityStatus.ON, statusOf(AbilityId.NOTIFICATIONS, isChosen = true, facts = granted))
        assertEquals(AbilityStatus.OFF, statusOf(AbilityId.NOTIFICATIONS, isChosen = false, facts = granted))
        assertEquals(AbilityStatus.NEEDS_ACCESS, statusOf(AbilityId.NOTIFICATIONS, isChosen = true, facts = nothingGranted))
    }

    @Test
    fun `an ability with some parts granted is partly on`() {
        val partial = facts(permissionsHeld = setOf(Manifest.permission.READ_CONTACTS))
        assertEquals(AbilityStatus.PARTLY_ON, statusOf(AbilityId.CONTACTS, isChosen = true, facts = partial))
    }

    @Test
    fun `health is not on this phone when Health Connect is missing, whatever the owner chose`() {
        val missing = facts(health = GrantFacts.HealthFacts(isAvailable = false, chosen = setOf(GrantFactsFixtures.healthSteps), held = setOf(GrantFactsFixtures.healthSteps)))
        assertEquals(AbilityStatus.NOT_ON_THIS_PHONE, statusOf(AbilityId.HEALTH, isChosen = true, facts = missing))
        assertEquals(AbilityStatus.NOT_ON_THIS_PHONE, statusOf(AbilityId.HEALTH, isChosen = false, facts = missing))
    }

    @Test
    fun `no other ability depends on Health Connect being here`() {
        val withoutHealthConnect = facts(shell = GrantFactsFixtures.reportedNothing, health = GrantFactsFixtures.healthMissing)
        (Abilities.listFor(GrantFactsFixtures.withCode).map { it.id } - AbilityId.HEALTH).forEach { id ->
            assertEquals(AbilityStatus.NEEDS_ACCESS, statusOf(id, isChosen = true, facts = withoutHealthConnect), id.key)
        }
    }

    @Test
    fun `Photos and files stays checking access while the Shell has not reported`() {
        assertEquals(AbilityStatus.CHECKING_ACCESS, statusOf(AbilityId.FILES, isChosen = true, facts = nothingGranted))
    }

    @Test
    fun `parts the Shell holds are missing when the Shell is not installed`() {
        val notInstalled = facts(shell = GrantFacts.ShellFacts.NotInstalled)
        assertEquals(List(3) { PartGrant.MISSING }, grantsOf(AbilityId.FILES, notInstalled))
    }

    @Test
    fun `Photos and files needs access once chosen when the Shell is not installed`() {
        val notInstalled = facts(shell = GrantFacts.ShellFacts.NotInstalled)
        assertEquals(AbilityStatus.NEEDS_ACCESS, statusOf(AbilityId.FILES, isChosen = true, facts = notInstalled))
        assertEquals(AbilityStatus.OFF, statusOf(AbilityId.FILES, isChosen = false, facts = notInstalled))
    }

    @Test
    fun `an installed Shell that has not reported leaves its parts unknown`() {
        val notReported = facts(shell = GrantFacts.ShellFacts.NoReportYet)
        assertEquals(List(3) { PartGrant.UNKNOWN }, grantsOf(AbilityId.FILES, notReported))
    }

    @Test
    fun `body sensors count as granted up to Android 15 and never count from Android 16`() {
        val bodySensors = facts(permissionsHeld = setOf(AskablePermissions.BODY_SENSORS), sdkLevel = 35)
        assertEquals(PartGrant.GRANTED, grantsOf(AbilityId.SENSORS, bodySensors)[1])
        val oldPermissionAtSixteen = facts(permissionsHeld = setOf(AskablePermissions.BODY_SENSORS), sdkLevel = 36)
        assertEquals(PartGrant.MISSING, grantsOf(AbilityId.SENSORS, oldPermissionAtSixteen)[1])
    }

    @Test
    fun `from Android 16 the body sensors part is granted by the heart rate permission`() {
        val heartRate = facts(permissionsHeld = setOf(AskablePermissions.READ_HEART_RATE), sdkLevel = 36)
        assertEquals(listOf(PartGrant.MISSING, PartGrant.GRANTED, PartGrant.MISSING), grantsOf(AbilityId.SENSORS, heartRate))
        val sameAtFifteen = facts(permissionsHeld = setOf(AskablePermissions.READ_HEART_RATE), sdkLevel = 35)
        assertEquals(PartGrant.MISSING, grantsOf(AbilityId.SENSORS, sameAtFifteen)[1])
    }

    @Test
    fun `health access that the owner revoked in Health Connect is no longer granted`() {
        val revoked = facts(health = GrantFacts.HealthFacts(isAvailable = true, chosen = setOf(GrantFactsFixtures.healthSteps), held = emptySet()))
        assertEquals(listOf(PartGrant.MISSING), grantsOf(AbilityId.HEALTH, revoked))
        assertEquals(AbilityStatus.NEEDS_ACCESS, statusOf(AbilityId.HEALTH, isChosen = true, facts = revoked))
    }

    @Test
    fun `health access Health Connect holds for types the owner never chose does not count as the owner's choice`() {
        val unchosen = facts(health = GrantFacts.HealthFacts(isAvailable = true, chosen = emptySet(), held = setOf(GrantFactsFixtures.healthSteps)))
        assertEquals(listOf(PartGrant.MISSING), grantsOf(AbilityId.HEALTH, unchosen))
    }

    @Test
    fun `health stays granted while any chosen type is still held`() {
        val some = facts(
            health = GrantFacts.HealthFacts(
                isAvailable = true,
                chosen = setOf(GrantFactsFixtures.healthSteps, GrantFactsFixtures.healthSleep),
                held = setOf(GrantFactsFixtures.healthSleep),
            ),
        )
        assertEquals(listOf(PartGrant.GRANTED), grantsOf(AbilityId.HEALTH, some))
    }
}
