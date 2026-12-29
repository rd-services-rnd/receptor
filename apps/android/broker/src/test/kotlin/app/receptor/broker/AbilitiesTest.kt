package app.receptor.broker

import app.receptor.broker.abilities.Abilities
import app.receptor.broker.abilities.AbilityStatusText
import app.receptor.broker.abilities.GrantFacts
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import receptor.core.abilities.AbilityId
import receptor.core.abilities.AbilityStatus
import receptor.core.abilities.AskablePermissions
import receptor.core.abilities.GrantKind
import receptor.core.abilities.GrantPart
import receptor.core.abilities.GrantStep
import receptor.core.abilities.NextGrant
import receptor.core.abilities.PartGrant
import receptor.core.abilities.PartKind
import android.Manifest

class AbilitiesTest {
    @Test
    fun `only a known ability name is found`() {
        assertEquals("messages", Abilities.find("messages", GrantFactsFixtures.withCode)?.id?.key)
        assertEquals(null, Abilities.find("boundary", GrantFactsFixtures.withCode))
        assertEquals(null, Abilities.find(null, GrantFactsFixtures.withCode))
    }

    @Test
    fun `every ability id but the screen has exactly one ability, in declared order`() {
        assertEquals(receptor.core.abilities.AbilityId.entries - AbilityId.SCREEN, Abilities.listFor(GrantFactsFixtures.withCode).map { it.id })
    }

    @Test
    fun `an agent that can only read is told what it can't do where every command acts`() {
        val abilities = Abilities.listFor(GrantFactsFixtures.withCode).filter { it.cannotAct != null }
        assertEquals(listOf(AbilityId.AGENT_NOTIFICATIONS, AbilityId.CAMERA), abilities.map { it.id })
    }

    @Test
    fun theOwnerOrderIsThisPhonesOrderAndHoldsEveryAbilityOnce() {
        val expected = listOf(
            AbilityId.NOTIFICATIONS,
            AbilityId.MESSAGES,
            AbilityId.CONTACTS,
            AbilityId.FILES,
            AbilityId.LOCATION,
            AbilityId.HEALTH,
            AbilityId.USAGE,
            AbilityId.SENSORS,
            AbilityId.AGENT_NOTIFICATIONS, AbilityId.CAMERA, AbilityId.PLAYBACK,
        )
        assertEquals(expected, Abilities.listOwnerOrder(GrantFactsFixtures.withCode).map { it.id })
        assertEquals(Abilities.listFor(GrantFactsFixtures.withCode).map { it.id }.toSet(), Abilities.listOwnerOrder(GrantFactsFixtures.withCode).map { it.id }.toSet())
    }

    @Test
    fun usableAbilitiesAreSortedIntoTheOwnerOrder() {
        val sorted = Abilities.toOwnerOrder(listOf(Abilities.get(AbilityId.LOCATION, GrantFactsFixtures.withCode), Abilities.get(AbilityId.CONTACTS, GrantFactsFixtures.withCode)))
        assertEquals(listOf(AbilityId.CONTACTS, AbilityId.LOCATION), sorted.map { it.id })
    }

    @Test
    fun `an ability that is on never shows access still held`() {
        val files = Abilities.get(receptor.core.abilities.AbilityId.FILES, GrantFactsFixtures.withCode)
        assertEquals(Abilities.StillHeld.NOTHING, Abilities.toStillHeld(files, isOn = true, granted = files.parts.map { true }))
    }

    @Test
    fun `files switched off while the Shell keeps storage access shows it is still on in Android`() {
        val files = Abilities.get(receptor.core.abilities.AbilityId.FILES, GrantFactsFixtures.withCode)
        assertEquals(Abilities.StillHeld.BY_SHELL, Abilities.toStillHeld(files, isOn = false, granted = listOf(false, false, true)))
        assertEquals(Abilities.StillHeld.NOTHING, Abilities.toStillHeld(files, isOn = false, granted = files.parts.map { false }))
    }

    @Test
    fun `an ability switched off while Receptor keeps a permission shows it is still listed`() {
        val contacts = Abilities.get(receptor.core.abilities.AbilityId.CONTACTS, GrantFactsFixtures.withCode)
        assertEquals(Abilities.StillHeld.BY_RECEPTOR, Abilities.toStillHeld(contacts, isOn = false, granted = listOf(true, false)))
    }

    @Test
    fun `health access alone is never reported as still held`() {
        val health = Abilities.get(receptor.core.abilities.AbilityId.HEALTH, GrantFactsFixtures.withCode)
        assertEquals(Abilities.StillHeld.NOTHING, Abilities.toStillHeld(health, isOn = false, granted = health.parts.map { true }))
    }

    @Test
    fun `each ability has the parts Android grants it`() {
        assertEquals(
            mapOf(
                AbilityId.NOTIFICATIONS to 1, AbilityId.HEALTH to 1, AbilityId.LOCATION to 1, AbilityId.MESSAGES to 1,
                AbilityId.CONTACTS to 4, AbilityId.FILES to 3, AbilityId.USAGE to 1, AbilityId.SENSORS to 3, AbilityId.AGENT_NOTIFICATIONS to 1, AbilityId.CAMERA to 1, AbilityId.PLAYBACK to 1,
            ),
            Abilities.listFor(GrantFactsFixtures.withCode).associate { it.id to it.parts.size },
        )
    }

    @Test
    fun `only the parts of Photos and files are held by the Shell`() {
        assertEquals(listOf(AbilityId.FILES), Abilities.listFor(GrantFactsFixtures.withCode).filter { a -> a.parts.any { it.shell } }.map { it.id })
        assertEquals(true, Abilities.get(AbilityId.FILES, GrantFactsFixtures.withCode).parts.all { it.shell })
    }

    @Test
    fun `every ability's real parts walk from off to needs access to on`() {
        Abilities.listFor(GrantFactsFixtures.withCode).forEach { a ->
            val none = a.parts.map { GrantPart(Abilities.toKind(it), PartGrant.MISSING, it.isOptional) }
            val every = a.parts.map { GrantPart(Abilities.toKind(it), PartGrant.GRANTED, it.isOptional) }
            assertEquals(AbilityStatus.OFF, AbilityStatus.build(true, false, none), a.name)
            assertEquals(AbilityStatus.NEEDS_ACCESS, AbilityStatus.build(true, true, none), a.name)
            assertEquals(AbilityStatus.ON, AbilityStatus.build(true, true, every), a.name)
            assertEquals(AbilityStatus.OFF, AbilityStatus.build(true, false, every), a.name)
        }
    }

    @Test
    fun `the ability status labels describe the phone switch and Android access`() {
        assertEquals(
            listOf("Not on this phone", "Off", "Needs Android access", "Checking access", "Partly on", "On"),
            AbilityStatus.entries.map { StringsXml.getText(AbilityStatusText.toLabel(it)) },
        )
    }

    @Test
    fun `the Android access row describes granted access`() {
        assertEquals(
            listOf("Not on this phone", "Not allowed", "Not allowed", "Checking access", "Partly allowed", "Allowed"),
            AbilityStatus.entries.map { StringsXml.getText(AbilityStatusText.toAndroidLabel(it)) },
        )
    }

    @Test
    fun `turning an ability on asks for the first step Android still needs`() {
        val locationPermissions = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        assertEquals(
            NextGrant.Ask(GrantStep(GrantKind.RUNTIME_PERMISSIONS, locationPermissions)),
            Abilities.findNextGrant(GrantFactsFixtures.facts(), AbilityId.LOCATION),
        )
        val withPrecise = GrantFactsFixtures.facts(permissionsHeld = locationPermissions.toSet())
        assertEquals(
            NextGrant.Complete,
            Abilities.findNextGrant(withPrecise, AbilityId.LOCATION),
        )
    }

    @Test
    fun `turning on a multi-part ability asks for every missing permission of the first step in one go`() {
        val nothingHeld = GrantFactsFixtures.facts()
        val reading = listOf(Manifest.permission.READ_CONTACTS, Manifest.permission.READ_CALENDAR)
        val changing = listOf(Manifest.permission.WRITE_CONTACTS, Manifest.permission.WRITE_CALENDAR)
        assertEquals(
            NextGrant.Ask(GrantStep(GrantKind.RUNTIME_PERMISSIONS, reading + changing)),
            Abilities.findNextGrant(nothingHeld, AbilityId.CONTACTS),
        )
        assertEquals(
            NextGrant.Offer(GrantStep(GrantKind.RUNTIME_PERMISSIONS, changing)),
            Abilities.findNextGrant(GrantFactsFixtures.facts(permissionsHeld = reading.toSet()), AbilityId.CONTACTS),
        )
    }

    @Test
    fun `turning an ability on starts nothing when every part is granted or the ability is not on this phone`() {
        val notificationAccessOn = GrantFactsFixtures.facts(specialAccessOn = setOf(Abilities.Special.NOTIFICATION_ACCESS))
        assertEquals(NextGrant.Complete, Abilities.findNextGrant(notificationAccessOn, AbilityId.NOTIFICATIONS))
        assertEquals(NextGrant.Complete, Abilities.findNextGrant(GrantFactsFixtures.facts(), AbilityId.SCREEN))
        val noHealthConnect = GrantFactsFixtures.facts(health = GrantFactsFixtures.healthMissing)
        assertEquals(NextGrant.Complete, Abilities.findNextGrant(noHealthConnect, AbilityId.HEALTH))
    }

    @Test
    fun `turning on Photos and files checks while the Shell has not reported and installs it when it is missing`() {
        assertEquals(NextGrant.Check, Abilities.findNextGrant(GrantFactsFixtures.facts(shell = GrantFacts.ShellFacts.NoReportYet), AbilityId.FILES))
        assertEquals(
            NextGrant.Ask(GrantStep.INSTALL_SHELL),
            Abilities.findNextGrant(GrantFactsFixtures.facts(shell = GrantFacts.ShellFacts.NotInstalled), AbilityId.FILES),
        )
    }

    @Test
    fun `Photos and files offers All files once photos, videos and music are allowed, and asks for nothing more`() {
        val mediaAllowed = GrantFactsFixtures.facts(shell = GrantFacts.ShellFacts.Reported(hasMedia = true, hasAudio = true, hasAllFiles = false))
        assertEquals(NextGrant.Offer(GrantStep(GrantKind.SHELL_ALL_FILES)), Abilities.findNextGrant(mediaAllowed, AbilityId.FILES))
        assertEquals(NextGrant.Complete, Abilities.findNextGrant(GrantFactsFixtures.facts(shell = GrantFactsFixtures.reportedEverything), AbilityId.FILES))
    }

    @Test
    fun `only All files and changing contacts and events are optional`() {
        assertEquals(
            listOf(R.string.abilities_part_change_contacts, R.string.abilities_part_change_events, R.string.abilities_part_all_files),
            Abilities.listFor(GrantFactsFixtures.withCode).flatMap { it.parts }.filter { it.isOptional }.map { it.name },
        )
    }

    @Test
    fun `the walk is checking while a chosen ability's Shell grants are unknown and not otherwise`() {
        val chosen = setOf(AbilityId.FILES)
        assertTrue(Abilities.isCheckingAccess(GrantFactsFixtures.facts(shell = GrantFacts.ShellFacts.NoReportYet), chosen))
        assertFalse(Abilities.isCheckingAccess(GrantFactsFixtures.facts(shell = GrantFactsFixtures.reportedNothing), chosen))
        assertFalse(Abilities.isCheckingAccess(GrantFactsFixtures.facts(shell = GrantFacts.ShellFacts.NoReportYet), emptySet()))
    }

    @Test
    fun `only abilities with a restricted settings page offer its guidance`() {
        assertEquals(
            setOf(AbilityId.NOTIFICATIONS, AbilityId.USAGE, AbilityId.PLAYBACK),
            AbilityId.entries.filter { Abilities.hasRestrictedPart(it, GrantFactsFixtures.withCode) }.toSet(),
        )
    }

    @Test
    fun `every part maps to the kind of grant Android asks for it by`() {
        val media = listOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
        assertEquals(
            mapOf(
                AbilityId.NOTIFICATIONS to listOf(PartKind.NotificationAccess),
                AbilityId.PLAYBACK to listOf(PartKind.NotificationAccess),
                AbilityId.AGENT_NOTIFICATIONS to listOf(PartKind.RuntimePermissions(listOf(Manifest.permission.POST_NOTIFICATIONS))),
                AbilityId.CAMERA to listOf(PartKind.RuntimePermissions(listOf(Manifest.permission.CAMERA))),
                AbilityId.HEALTH to listOf(PartKind.HealthConnect),
                AbilityId.LOCATION to listOf(
                    PartKind.PreciseLocation(listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)),
                ),
                AbilityId.MESSAGES to listOf(
                    PartKind.RuntimePermissions(listOf(Manifest.permission.READ_PHONE_STATE, Manifest.permission.CALL_PHONE, Manifest.permission.ANSWER_PHONE_CALLS)),
                ),
                AbilityId.CONTACTS to listOf(
                    PartKind.RuntimePermissions(listOf(Manifest.permission.READ_CONTACTS)),
                    PartKind.RuntimePermissions(listOf(Manifest.permission.READ_CALENDAR)),
                    PartKind.RuntimePermissions(listOf(Manifest.permission.WRITE_CONTACTS)),
                    PartKind.RuntimePermissions(listOf(Manifest.permission.WRITE_CALENDAR)),
                ),
                AbilityId.FILES to listOf(
                    PartKind.ShellPermissions(media),
                    PartKind.ShellPermissions(listOf(Manifest.permission.READ_MEDIA_AUDIO)),
                    PartKind.ShellAllFiles,
                ),
                AbilityId.USAGE to listOf(PartKind.UsageAccess),
                AbilityId.SENSORS to listOf(
                    PartKind.RuntimePermissions(listOf(Manifest.permission.ACTIVITY_RECOGNITION)),
                    PartKind.RuntimePermissions(listOf(Manifest.permission.BODY_SENSORS)),
                    PartKind.RuntimePermissions(listOf(Manifest.permission.BLUETOOTH_CONNECT)),
                ),
            ),
            Abilities.listFor(GrantFactsFixtures.withCode).associate { it.id to it.parts.map(Abilities::toKind) },
        )
    }

    @Test
    fun `the Sensors batch asks for body sensors up to Android 15 and the heart rate permission from Android 16`() {
        val sensors = Abilities.get(AbilityId.SENSORS, GrantFactsFixtures.withCode)
        assertEquals(
            GrantStep(GrantKind.RUNTIME_PERMISSIONS, listOf(AskablePermissions.BODY_SENSORS)),
            Abilities.toStep(sensors.parts[1], GrantFactsFixtures.facts(sdkLevel = 35)),
        )
        assertEquals(
            GrantStep(GrantKind.RUNTIME_PERMISSIONS, listOf(AskablePermissions.READ_HEART_RATE)),
            Abilities.toStep(sensors.parts[1], GrantFactsFixtures.facts(sdkLevel = 36)),
        )
        val plans = listOf(35, 36).associateWith { Abilities.planGrants(GrantFactsFixtures.facts(sdkLevel = it), setOf(AbilityId.SENSORS)).single().permissions }
        assertEquals(
            mapOf(
                35 to listOf(Manifest.permission.ACTIVITY_RECOGNITION, AskablePermissions.BODY_SENSORS, Manifest.permission.BLUETOOTH_CONNECT),
                36 to listOf(Manifest.permission.ACTIVITY_RECOGNITION, AskablePermissions.READ_HEART_RATE, Manifest.permission.BLUETOOTH_CONNECT),
            ),
            plans,
        )
    }

    @Test
    fun `the core name of the body sensors permission is the one Android declares`() {
        assertEquals(Manifest.permission.BODY_SENSORS, AskablePermissions.BODY_SENSORS)
    }

    @Test
    fun `the core name of the background location permission is the one Android declares`() {
        assertEquals(Manifest.permission.ACCESS_BACKGROUND_LOCATION, AskablePermissions.ACCESS_BACKGROUND_LOCATION)
    }

    @Test
    fun `only the Sensors ability names the body sensors permission, so every use goes through the Android level rule`() {
        val sources = BrokerSourceTree.broker.listFiles()
        val namers = sources.filter { "permission.BODY_SENSORS" in it.readText() }.map { it.name }
        assertEquals(listOf("Abilities.kt"), namers)
    }
}
