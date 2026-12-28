package app.receptor.broker

import android.Manifest
import app.receptor.broker.abilities.GrantStepText
import receptor.core.abilities.AskablePermissions
import receptor.core.abilities.GrantKind
import receptor.core.abilities.GrantStep
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GrantStepTextTest {
    private fun lineOf(step: GrantStep, isBlocked: Boolean): String =
        GrantStepText.toText(step, isBlocked).buildLine { id, args -> StringsXml.getText(id).format(*args.toTypedArray()) }

    @Test fun `every step has a title, a line and a button`() {
        GrantKind.entries.forEach { kind ->
            val text = GrantStepText.toText(kind, isBlocked = false)
            listOf(text.title, text.line, text.button).forEach { assertTrue(StringsXml.getText(it).isNotBlank(), kind.name) }
        }
    }

    @Test fun `only the permission steps change once Android will not ask again`() {
        val permissionSteps = listOf(GrantKind.RUNTIME_PERMISSIONS, GrantKind.BACKGROUND_LOCATION)
        GrantKind.entries.filter { it !in permissionSteps }.forEach {
            assertEquals(GrantStepText.toText(it, isBlocked = false), GrantStepText.toText(it, isBlocked = true), it.name)
        }
        permissionSteps.forEach {
            val blocked = GrantStepText.toText(it, isBlocked = true)
            assertEquals(GrantStepText.toText(it, isBlocked = false).title, blocked.title, it.name)
            assertEquals("Open permissions", StringsXml.getText(blocked.button), it.name)
        }
        assertEquals(
            "Android won't ask again. On the next page, tap Permissions and allow it.",
            StringsXml.getText(GrantStepText.toText(GrantKind.RUNTIME_PERMISSIONS, isBlocked = true).line),
        )
        assertEquals(
            "Android won't ask again. On the next page, tap Permissions, then Location, and choose Allow all the time.",
            StringsXml.getText(GrantStepText.toText(GrantKind.BACKGROUND_LOCATION, isBlocked = true).line),
        )
    }

    @Test fun `the steps that open an access page say so and the others say allow`() {
        val opens = GrantKind.entries.filter { StringsXml.getText(GrantStepText.toText(it, false).button) == "Open" }
        assertEquals(listOf(GrantKind.TEXTS_PERMISSIONS, GrantKind.SHELL_ALL_FILES, GrantKind.NOTIFICATION_ACCESS, GrantKind.ACCESSIBILITY, GrantKind.USAGE_ACCESS), opens)
    }

    @Test fun `each access page step has its own line`() {
        val accessKinds = listOf(GrantKind.NOTIFICATION_ACCESS, GrantKind.ACCESSIBILITY, GrantKind.USAGE_ACCESS)
        assertEquals(accessKinds.size, accessKinds.map { GrantStepText.toText(it, isBlocked = false).line }.distinct().size)
    }

    @Test fun `the install step says download and what follows it`() {
        val text = GrantStepText.toText(GrantKind.INSTALL_SHELL, isBlocked = false)
        assertEquals("Receptor Code", StringsXml.getText(text.title))
        assertEquals("Download and install it, then allow access to photos and files.", StringsXml.getText(text.line))
        assertEquals("Download", StringsXml.getText(text.button))
    }

    @Test fun `no string types a step count`() {
        assertEquals(emptyMap(), (StringsXml.texts + StringsXml.textsFromApi36).filterValues { Regex("Step \\d+ of \\d+").containsMatchIn(it) })
    }

    @Test fun `the progress line counts steps`() {
        assertEquals("Step %1\$d of %2\$d", StringsXml.texts.getValue("grants_progress"))
    }

    @Test fun `runtime permissions name one, two, or more matching parts when blocked or askable`() {
        val onePart = GrantStep(GrantKind.RUNTIME_PERMISSIONS, listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        assertEquals("Allow Precise location when Android asks.", lineOf(onePart, isBlocked = false))
        assertEquals("Android won't ask again. On the next page, tap Permissions and allow Precise location.", lineOf(onePart, isBlocked = true))

        val partialPart = GrantStep(GrantKind.RUNTIME_PERMISSIONS, listOf(Manifest.permission.ACCESS_FINE_LOCATION))
        assertEquals("Allow Precise location when Android asks.", lineOf(partialPart, isBlocked = false))

        val twoParts = GrantStep(GrantKind.RUNTIME_PERMISSIONS, listOf(Manifest.permission.READ_CONTACTS, Manifest.permission.READ_CALENDAR))
        assertEquals("Allow Contacts and Calendar when Android asks.", lineOf(twoParts, isBlocked = false))
        assertEquals("Android won't ask again. On the next page, tap Permissions and allow Contacts and Calendar.", lineOf(twoParts, isBlocked = true))

        val threeParts = GrantStep(
            GrantKind.RUNTIME_PERMISSIONS,
            listOf(
                Manifest.permission.READ_PHONE_STATE,
                Manifest.permission.CALL_PHONE,
                Manifest.permission.ANSWER_PHONE_CALLS,
                Manifest.permission.READ_CONTACTS,
                Manifest.permission.READ_CALENDAR,
            ),
        )
        assertEquals("Allow Phone, Contacts and Calendar when Android asks.", lineOf(threeParts, isBlocked = false))
        assertEquals("Android won't ask again. On the next page, tap Permissions and allow Phone, Contacts and Calendar.", lineOf(threeParts, isBlocked = true))
    }

    @Test fun `matched part names follow owner order and deduplicate`() {
        val mixedOrder = GrantStep(
            GrantKind.RUNTIME_PERMISSIONS,
            listOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.READ_CONTACTS,
                Manifest.permission.ANSWER_PHONE_CALLS,
                Manifest.permission.READ_PHONE_STATE,
                Manifest.permission.READ_CALENDAR,
            ),
        )
        assertEquals("Allow Phone, Contacts, Calendar and Precise location when Android asks.", lineOf(mixedOrder, isBlocked = false))
    }

    @Test fun `body sensors and heart rate permissions resolve to Body sensors`() {
        val bodySensors = GrantStep(GrantKind.RUNTIME_PERMISSIONS, listOf(AskablePermissions.BODY_SENSORS))
        val api36 = GrantStep(GrantKind.RUNTIME_PERMISSIONS, listOf(AskablePermissions.READ_HEART_RATE))
        assertEquals("Allow Body sensors when Android asks.", lineOf(bodySensors, isBlocked = false))
        assertEquals("Android won't ask again. On the next page, tap Permissions and allow Body sensors.", lineOf(api36, isBlocked = true))
    }

    @Test fun `shell permissions name the matching media parts`() {
        val both = GrantStep(
            GrantKind.SHELL_PERMISSIONS,
            listOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_AUDIO),
        )
        assertEquals("Allow Photos and videos and Music and audio when Android asks.", lineOf(both, isBlocked = false))

        val videosOnly = GrantStep(GrantKind.SHELL_PERMISSIONS, listOf(Manifest.permission.READ_MEDIA_VIDEO))
        assertEquals("Allow Photos and videos when Android asks.", lineOf(videosOnly, isBlocked = false))

        val audioOnly = GrantStep(GrantKind.SHELL_PERMISSIONS, listOf(Manifest.permission.READ_MEDIA_AUDIO))
        assertEquals("Allow Music and audio when Android asks.", lineOf(audioOnly, isBlocked = false))
    }

    @Test fun `empty or unknown permissions fall back to the generic copy`() {
        val unknownRuntime = GrantStep(GrantKind.RUNTIME_PERMISSIONS, listOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.READ_MEDIA_IMAGES))
        assertEquals("Allow what Android asks for.", lineOf(GrantStep(GrantKind.RUNTIME_PERMISSIONS), isBlocked = false))
        assertEquals("Allow what Android asks for.", lineOf(unknownRuntime, isBlocked = false))
        assertEquals("Android won't ask again. On the next page, tap Permissions and allow it.", lineOf(unknownRuntime, isBlocked = true))

        val unknownShell = GrantStep(GrantKind.SHELL_PERMISSIONS, listOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.READ_CONTACTS))
        assertEquals("Allow access when Android asks.", lineOf(GrantStep(GrantKind.SHELL_PERMISSIONS), isBlocked = false))
        assertEquals("Allow access when Android asks.", lineOf(unknownShell, isBlocked = false))
    }

    @Test fun `a step that asks for one part is named after it`() {
        val precise = GrantStep(GrantKind.RUNTIME_PERMISSIONS, GrantFactsFixtures.locationPermissions.toList())
        assertEquals("Precise location", StringsXml.getText(GrantStepText.toText(precise, isBlocked = false).title))
        val audio = GrantStep(GrantKind.SHELL_PERMISSIONS, listOf(Manifest.permission.READ_MEDIA_AUDIO))
        assertEquals("Music and audio", StringsXml.getText(GrantStepText.toText(audio, isBlocked = false).title))
        val contactsAndCalendar = GrantStep(GrantKind.RUNTIME_PERMISSIONS, listOf(Manifest.permission.READ_CONTACTS, Manifest.permission.READ_CALENDAR))
        assertEquals("Permissions", StringsXml.getText(GrantStepText.toText(contactsAndCalendar, isBlocked = false).title))
    }
}
