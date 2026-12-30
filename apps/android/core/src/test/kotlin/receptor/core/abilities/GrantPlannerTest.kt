package receptor.core.abilities

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import receptor.core.update.InstallSource

class GrantPlannerTest {
    private val missing = PartGrant.MISSING
    private val granted = PartGrant.GRANTED
    private val unknown = PartGrant.UNKNOWN

    private val contacts = PartKind.RuntimePermissions(listOf("READ_CONTACTS"))
    private val calendar = PartKind.RuntimePermissions(listOf("READ_CALENDAR"))
    private val sms = PartKind.RuntimePermissions(listOf("READ_SMS", "RECEIVE_SMS"))
    private val texts = PartKind.TextsPermissions(listOf("READ_SMS", "RECEIVE_SMS", "SEND_SMS"))
    private val precise = PartKind.PreciseLocation(listOf("ACCESS_FINE_LOCATION", "ACCESS_COARSE_LOCATION"))
    private val media = PartKind.ShellPermissions(listOf("READ_MEDIA_IMAGES", "READ_MEDIA_VIDEO"))
    private val audio = PartKind.ShellPermissions(listOf("READ_MEDIA_AUDIO"))

    private fun ability(vararg parts: Pair<PartKind, PartGrant>): List<GrantPart> = parts.map { GrantPart(it.first, it.second) }

    private fun optional(grant: PartGrant): GrantPart = GrantPart(PartKind.ShellAllFiles, grant, isOptional = true)

    private fun kinds(plan: List<GrantStep>) = plan.map { it.kind }

    private fun planGrants(abilities: List<List<GrantPart>>, isShellInstalled: Boolean = true, sdkLevel: Int = 35) =
        GrantPlanner.plan(abilities, isShellInstalled, sdkLevel)

    @Test
    fun `nothing missing means nothing to do`() {
        assertEquals(emptyList(), planGrants(emptyList()))
        assertEquals(emptyList(), planGrants(listOf(ability(contacts to granted, PartKind.UsageAccess to granted))))
    }

    @Test
    fun `every missing ordinary permission across abilities is one batch`() {
        val plan = planGrants(listOf(ability(contacts to missing, calendar to missing), ability(sms to missing)))
        assertEquals(listOf(GrantStep(GrantKind.RUNTIME_PERMISSIONS, listOf("READ_CONTACTS", "READ_CALENDAR", "READ_SMS", "RECEIVE_SMS"))), plan)
    }

    @Test
    fun `a permission that is already granted stays out of the batch`() {
        val plan = planGrants(listOf(ability(contacts to granted, calendar to missing)))
        assertEquals(listOf(GrantStep(GrantKind.RUNTIME_PERMISSIONS, listOf("READ_CALENDAR"))), plan)
    }

    @Test
    fun `the same permission asked by two parts is listed once`() {
        val plan = planGrants(listOf(ability(contacts to missing), ability(contacts to missing)))
        assertEquals(listOf("READ_CONTACTS"), plan.single().permissions)
    }

    @Test
    fun `precise location joins the batch`() {
        val plan = planGrants(listOf(ability(precise to missing, PartKind.BackgroundLocation to missing)))
        assertEquals(listOf(GrantStep(GrantKind.RUNTIME_PERMISSIONS, listOf("ACCESS_FINE_LOCATION", "ACCESS_COARSE_LOCATION"))), plan)
    }

    @Test
    fun `background location waits until precise location is granted`() {
        assertEquals(emptyList(), kinds(planGrants(listOf(ability(precise to unknown, PartKind.BackgroundLocation to missing)))))
        assertEquals(
            listOf(GrantKind.BACKGROUND_LOCATION),
            kinds(planGrants(listOf(ability(precise to granted, PartKind.BackgroundLocation to missing)))),
        )
    }

    @Test
    fun `background location comes after the batch that grants precise location`() {
        val before = planGrants(listOf(ability(precise to missing, PartKind.BackgroundLocation to missing), ability(contacts to missing)))
        assertEquals(listOf(GrantKind.RUNTIME_PERMISSIONS), kinds(before))
        val after = planGrants(listOf(ability(precise to granted, PartKind.BackgroundLocation to missing), ability(contacts to missing)))
        assertEquals(listOf(GrantKind.RUNTIME_PERMISSIONS, GrantKind.BACKGROUND_LOCATION), kinds(after))
    }

    @Test
    fun `background location that is granted needs no step`() {
        assertEquals(emptyList(), planGrants(listOf(ability(precise to granted, PartKind.BackgroundLocation to granted))))
    }

    @Test
    fun `the Shell's photo, video and audio permissions are one step`() {
        val plan = planGrants(listOf(ability(media to missing, audio to missing, PartKind.ShellAllFiles to granted)))
        assertEquals(listOf(GrantStep(GrantKind.SHELL_PERMISSIONS, listOf("READ_MEDIA_IMAGES", "READ_MEDIA_VIDEO", "READ_MEDIA_AUDIO"))), plan)
    }

    @Test
    fun `an optional part makes no step in the plan`() {
        assertEquals(emptyList(), planGrants(listOf(ability(media to granted, audio to granted) + optional(missing))))
        assertEquals(
            listOf(GrantKind.SHELL_PERMISSIONS),
            kinds(planGrants(listOf(ability(media to missing, audio to granted) + optional(missing)))),
        )
    }

    @Test
    fun `an optional part that is not reported yet is not checking`() {
        assertEquals(false, GrantPlanner.isChecking(listOf(ability(media to granted) + optional(unknown))))
    }

    @Test
    fun `the Shell's all files access is its own step`() {
        assertEquals(listOf(GrantStep(GrantKind.SHELL_ALL_FILES)), planGrants(listOf(ability(media to granted, PartKind.ShellAllFiles to missing))))
    }

    @Test
    fun `Shell parts the Shell has not reported yet make no step`() {
        assertEquals(emptyList(), planGrants(listOf(ability(media to unknown, audio to unknown, PartKind.ShellAllFiles to unknown))))
    }

    @Test
    fun `Shell parts that are known and missing sit beside the ones still unknown`() {
        val plan = planGrants(listOf(ability(media to missing, audio to unknown, PartKind.ShellAllFiles to unknown)))
        assertEquals(listOf(GrantStep(GrantKind.SHELL_PERMISSIONS, listOf("READ_MEDIA_IMAGES", "READ_MEDIA_VIDEO"))), plan)
    }

    @Test
    fun `the Health Connect chooser is a step when Health access is missing`() {
        assertEquals(listOf(GrantStep(GrantKind.HEALTH_CONNECT)), planGrants(listOf(ability(PartKind.HealthConnect to missing))))
    }

    @Test
    fun `each access page gets one step of its own`() {
        val plan = planGrants(
            listOf(ability(PartKind.UsageAccess to missing), ability(PartKind.Accessibility to missing), ability(PartKind.NotificationAccess to missing)),
        )
        assertEquals(listOf(GrantKind.NOTIFICATION_ACCESS, GrantKind.ACCESSIBILITY, GrantKind.USAGE_ACCESS), kinds(plan))
        assertEquals(listOf(true, true, true), plan.map { it.kind.canBeRestricted })
    }

    @Test
    fun `only notification access, accessibility and usage access can be blocked as restricted settings`() {
        assertEquals(
            setOf(GrantKind.NOTIFICATION_ACCESS, GrantKind.ACCESSIBILITY, GrantKind.USAGE_ACCESS),
            GrantKind.entries.filter { it.canBeRestricted }.toSet(),
        )
    }

    @Test
    fun `usage access opens Android's page first, and explains the block after a try unless Google Play installed Receptor`() {
        val outside = InstallSource.RECEPTOR_SH
        assertFalse(GrantKind.USAGE_ACCESS.shouldGuide(wasTried = false, outside))
        assertTrue(GrantKind.USAGE_ACCESS.shouldGuide(wasTried = true, outside))
        assertFalse(GrantKind.USAGE_ACCESS.shouldGuide(wasTried = true, InstallSource.GOOGLE_PLAY))
        assertTrue(GrantKind.NOTIFICATION_ACCESS.shouldGuide(wasTried = false, InstallSource.GOOGLE_PLAY))
        assertTrue(GrantKind.ACCESSIBILITY.shouldGuide(wasTried = false, outside))
        assertFalse(GrantKind.HEALTH_CONNECT.shouldGuide(wasTried = true, outside))
    }

    @Test
    fun `steps come in a fixed order whatever order the abilities are given`() {
        val abilities = listOf(
            ability(PartKind.UsageAccess to missing),
            ability(PartKind.Accessibility to missing),
            ability(PartKind.NotificationAccess to missing),
            ability(media to missing, PartKind.ShellAllFiles to missing),
            ability(PartKind.HealthConnect to missing),
            ability(precise to granted, PartKind.BackgroundLocation to missing),
            ability(texts to missing),
            ability(contacts to missing),
        )
        val expected = listOf(
            GrantKind.RUNTIME_PERMISSIONS, GrantKind.BACKGROUND_LOCATION, GrantKind.TEXTS_PERMISSIONS, GrantKind.HEALTH_CONNECT, GrantKind.SHELL_PERMISSIONS,
            GrantKind.SHELL_ALL_FILES, GrantKind.NOTIFICATION_ACCESS, GrantKind.ACCESSIBILITY, GrantKind.USAGE_ACCESS,
        )
        assertEquals(expected, kinds(planGrants(abilities)))
        assertEquals(expected, kinds(planGrants(abilities.reversed())))
        assertEquals(GrantKind.entries - GrantKind.INSTALL_SHELL, expected)
    }

    @Test
    fun `a part kind gives the step that asks for it, with its permissions`() {
        assertEquals(GrantStep(GrantKind.RUNTIME_PERMISSIONS, listOf("READ_CONTACTS")), GrantStep.buildFor(contacts, isShellInstalled = true, sdkLevel = 35))
        assertEquals(GrantStep(GrantKind.RUNTIME_PERMISSIONS, precise.permissions), GrantStep.buildFor(precise, isShellInstalled = true, sdkLevel = 35))
        assertEquals(
            GrantStep(GrantKind.BACKGROUND_LOCATION, listOf("android.permission.ACCESS_BACKGROUND_LOCATION")),
            GrantStep.buildFor(PartKind.BackgroundLocation, isShellInstalled = true, sdkLevel = 35),
        )
        assertEquals(GrantStep(GrantKind.SHELL_PERMISSIONS, audio.permissions), GrantStep.buildFor(audio, isShellInstalled = true, sdkLevel = 35))
        assertEquals(GrantStep(GrantKind.SHELL_ALL_FILES), GrantStep.buildFor(PartKind.ShellAllFiles, isShellInstalled = true, sdkLevel = 35))
    }

    @Test
    fun `a Shell that is not installed gets one install step in place of both Shell steps`() {
        val abilities = listOf(ability(media to missing, audio to missing, PartKind.ShellAllFiles to missing))
        assertEquals(listOf(GrantStep(GrantKind.INSTALL_SHELL)), planGrants(abilities, isShellInstalled = false))
        assertEquals(listOf(GrantKind.SHELL_PERMISSIONS, GrantKind.SHELL_ALL_FILES), kinds(planGrants(abilities, isShellInstalled = true)))
    }

    @Test
    fun `the install step carries no permissions whatever the missing Shell parts ask for`() {
        val plan = planGrants(listOf(ability(media to missing, audio to missing)), isShellInstalled = false)
        assertEquals(emptyList(), plan.single().permissions)
    }

    @Test
    fun `the install step sits where the Shell steps were`() {
        val abilities = listOf(
            ability(PartKind.UsageAccess to missing),
            ability(media to missing, PartKind.ShellAllFiles to missing),
            ability(PartKind.HealthConnect to missing),
            ability(contacts to missing),
        )
        assertEquals(
            listOf(GrantKind.RUNTIME_PERMISSIONS, GrantKind.HEALTH_CONNECT, GrantKind.INSTALL_SHELL, GrantKind.USAGE_ACCESS),
            kinds(planGrants(abilities, isShellInstalled = false)),
        )
    }

    @Test
    fun `an installed Shell that has not reported makes no step, installed or not`() {
        val unreported = listOf(ability(media to unknown, audio to unknown, PartKind.ShellAllFiles to unknown))
        assertEquals(emptyList(), planGrants(unreported, isShellInstalled = true))
        assertEquals(emptyList(), planGrants(unreported, isShellInstalled = false))
    }

    @Test
    fun `no Shell part to grant means no install step even when the Shell is not installed`() {
        assertEquals(emptyList(), planGrants(listOf(ability(contacts to granted, PartKind.UsageAccess to granted)), isShellInstalled = false))
        assertEquals(emptyList(), planGrants(emptyList(), isShellInstalled = false))
    }

    @Test
    fun `Shell parts that are granted need no install step`() {
        assertEquals(emptyList(), planGrants(listOf(ability(media to granted, PartKind.ShellAllFiles to granted)), isShellInstalled = false))
    }

    @Test
    fun `with the Shell not installed the fixed order has the install step where the Shell steps are`() {
        val everything = listOf(
            ability(PartKind.UsageAccess to missing),
            ability(PartKind.Accessibility to missing),
            ability(PartKind.NotificationAccess to missing),
            ability(media to missing, PartKind.ShellAllFiles to missing),
            ability(PartKind.HealthConnect to missing),
            ability(precise to granted, PartKind.BackgroundLocation to missing),
            ability(texts to missing),
            ability(contacts to missing),
        )
        assertEquals(
            listOf(
                GrantKind.RUNTIME_PERMISSIONS, GrantKind.BACKGROUND_LOCATION, GrantKind.TEXTS_PERMISSIONS, GrantKind.HEALTH_CONNECT, GrantKind.INSTALL_SHELL,
                GrantKind.NOTIFICATION_ACCESS, GrantKind.ACCESSIBILITY, GrantKind.USAGE_ACCESS,
            ),
            kinds(planGrants(everything, isShellInstalled = false)),
        )
        assertEquals(GrantKind.entries - GrantKind.SHELL_PERMISSIONS - GrantKind.SHELL_ALL_FILES, kinds(planGrants(everything, isShellInstalled = false)))
    }

    @Test
    fun `a Shell part asks for the install step while the Shell is missing and for its own step once it is there`() {
        assertEquals(GrantStep(GrantKind.INSTALL_SHELL), GrantStep.buildFor(audio, isShellInstalled = false, sdkLevel = 35))
        assertEquals(GrantStep(GrantKind.INSTALL_SHELL), GrantStep.buildFor(PartKind.ShellAllFiles, isShellInstalled = false, sdkLevel = 35))
        assertEquals(GrantStep(GrantKind.SHELL_PERMISSIONS, audio.permissions), GrantStep.buildFor(audio, isShellInstalled = true, sdkLevel = 35))
        assertEquals(GrantStep(GrantKind.RUNTIME_PERMISSIONS, listOf("READ_CONTACTS")), GrantStep.buildFor(contacts, isShellInstalled = false, sdkLevel = 35))
    }

    @Test
    fun `only the two Shell steps are held by the Shell`() {
        assertEquals(setOf(GrantKind.SHELL_PERMISSIONS, GrantKind.SHELL_ALL_FILES), GrantKind.entries.filter { it.isHeldByShell }.toSet())
    }

    private val bodySensors = PartKind.RuntimePermissions(listOf(AskablePermissions.BODY_SENSORS))

    @Test
    fun `up to Android 15 the batch asks for body sensors`() {
        listOf(34, 35).forEach { sdkLevel ->
            val plan = planGrants(listOf(ability(contacts to missing, bodySensors to missing)), sdkLevel = sdkLevel)
            assertEquals(listOf("READ_CONTACTS", AskablePermissions.BODY_SENSORS), plan.single().permissions, "API $sdkLevel")
        }
    }

    @Test
    fun `from Android 16 the batch asks for the heart rate permission and never for body sensors`() {
        listOf(36, 37).forEach { sdkLevel ->
            val plan = planGrants(listOf(ability(contacts to missing, bodySensors to missing)), sdkLevel = sdkLevel)
            assertEquals(listOf("READ_CONTACTS", AskablePermissions.READ_HEART_RATE), plan.single().permissions, "API $sdkLevel")
        }
    }

    @Test
    fun `the step for one part asks for what its Android level grants`() {
        assertEquals(GrantStep(GrantKind.RUNTIME_PERMISSIONS, listOf(AskablePermissions.BODY_SENSORS)), GrantStep.buildFor(bodySensors, true, 35))
        assertEquals(GrantStep(GrantKind.RUNTIME_PERMISSIONS, listOf(AskablePermissions.READ_HEART_RATE)), GrantStep.buildFor(bodySensors, true, 36))
    }
    private fun nextOf(vararg parts: Pair<PartKind, PartGrant>, isShellInstalled: Boolean = true) =
        GrantPlanner.next(ability(*parts), isShellInstalled, sdkLevel = 35)

    private fun nextOf(parts: List<GrantPart>, isShellInstalled: Boolean = true) = GrantPlanner.next(parts, isShellInstalled, sdkLevel = 35)

    @Test
    fun `the next grant for an ability is its first step with every missing permission of that step`() {
        val next = nextOf(sms to missing, contacts to missing, calendar to granted)
        assertEquals(NextGrant.Ask(GrantStep(GrantKind.RUNTIME_PERMISSIONS, listOf("READ_SMS", "RECEIVE_SMS", "READ_CONTACTS"))), next)
    }

    @Test
    fun `an ability with nothing missing and nothing unknown is complete`() {
        assertEquals(NextGrant.Complete, nextOf(contacts to granted, calendar to granted))
    }

    @Test
    fun `an ability whose Shell grants are not reported yet is checking not complete`() {
        assertEquals(NextGrant.Check, nextOf(media to unknown, audio to unknown, PartKind.ShellAllFiles to unknown))
    }

    @Test
    fun `a missing step wins over an unknown one`() {
        val next = nextOf(contacts to missing, media to unknown)
        assertEquals(NextGrant.Ask(GrantStep(GrantKind.RUNTIME_PERMISSIONS, listOf("READ_CONTACTS"))), next)
    }

    @Test
    fun `background location is not the next grant until precise location is granted`() {
        assertEquals(NextGrant.Check, nextOf(precise to unknown, PartKind.BackgroundLocation to missing))
        assertEquals(
            NextGrant.Ask(GrantStep(GrantKind.BACKGROUND_LOCATION, listOf(AskablePermissions.ACCESS_BACKGROUND_LOCATION))),
            nextOf(precise to granted, PartKind.BackgroundLocation to missing),
        )
    }

    @Test
    fun `the Shell not being installed makes the files step an install`() {
        assertEquals(NextGrant.Ask(GrantStep.INSTALL_SHELL), nextOf(media to missing, audio to missing, isShellInstalled = false))
    }

    @Test
    fun `the next grant follows the plan's order`() {
        assertEquals(
            NextGrant.Ask(GrantStep(GrantKind.RUNTIME_PERMISSIONS, precise.permissions)),
            nextOf(precise to missing, PartKind.BackgroundLocation to missing),
        )
        assertEquals(
            NextGrant.Ask(GrantStep(GrantKind.SHELL_PERMISSIONS, media.permissions + audio.permissions)),
            nextOf(ability(media to missing, audio to missing) + optional(missing)),
        )
        assertEquals(NextGrant.Ask(GrantStep(GrantKind.NOTIFICATION_ACCESS)), nextOf(PartKind.NotificationAccess to missing))
    }

    @Test
    fun `an optional part is offered once every required part is granted`() {
        assertEquals(
            NextGrant.Offer(GrantStep(GrantKind.SHELL_ALL_FILES)),
            nextOf(ability(media to granted, audio to granted) + optional(missing)),
        )
    }

    @Test
    fun `an optional part is asked for together with a missing required part of the same kind`() {
        val changeContacts = GrantPart(PartKind.RuntimePermissions(listOf("WRITE_CONTACTS")), missing, isOptional = true)
        val parts = ability(contacts to missing, calendar to granted) + changeContacts + optional(missing)
        val asked = GrantStep(GrantKind.RUNTIME_PERMISSIONS, listOf("READ_CONTACTS", "WRITE_CONTACTS"))
        assertEquals(NextGrant.Ask(asked), nextOf(parts))
        assertEquals(listOf(asked), planGrants(listOf(parts)))
        assertEquals(emptyList(), planGrants(listOf(ability(contacts to granted) + changeContacts)))
    }

    @Test
    fun `reading leaves out every part that is only for changes, optional or not`() {
        val changeContacts = GrantPart(PartKind.RuntimePermissions(listOf("WRITE_CONTACTS")), missing, isOptional = true, isForChanges = true)
        val sendTexts = GrantPart(PartKind.TextsPermissions(listOf("SEND_SMS")), missing, isForChanges = true)
        val reading = ability(contacts to missing)
        assertEquals(reading, GrantPart.listForReading(reading + changeContacts + sendTexts))
    }

    @Test
    fun `turning an ability on asks for what is missing and for an optional permission, but never for all files`() {
        val changeContacts = GrantStep(GrantKind.RUNTIME_PERMISSIONS, listOf("WRITE_CONTACTS"))
        assertEquals(changeContacts, NextGrant.Ask(changeContacts).findStepForSwitch())
        assertEquals(changeContacts, NextGrant.Offer(changeContacts).findStepForSwitch())
        assertEquals(null, NextGrant.Offer(GrantStep(GrantKind.SHELL_ALL_FILES)).findStepForSwitch())
        assertEquals(null, NextGrant.Check.findStepForSwitch())
        assertEquals(null, NextGrant.Complete.findStepForSwitch())
    }

    @Test
    fun `an optional part is not offered while a required part is unreported`() {
        assertEquals(NextGrant.Check, nextOf(ability(media to unknown, audio to granted) + optional(missing)))
    }

    @Test
    fun `an ability whose optional part is granted too is complete`() {
        assertEquals(NextGrant.Complete, nextOf(ability(media to granted, audio to granted) + optional(granted)))
    }

    @Test
    fun `checking is true when any chosen ability has an unknown part`() {
        assertEquals(true, GrantPlanner.isChecking(listOf(ability(contacts to granted), ability(media to unknown))))
        assertEquals(false, GrantPlanner.isChecking(listOf(ability(contacts to missing), ability(media to granted))))
        assertEquals(false, GrantPlanner.isChecking(emptyList()))
    }
}
