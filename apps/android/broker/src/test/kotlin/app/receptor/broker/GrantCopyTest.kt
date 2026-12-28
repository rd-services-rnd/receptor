package app.receptor.broker

import app.receptor.broker.abilities.GrantStepText
import receptor.core.abilities.GrantKind
import kotlin.test.Test
import kotlin.test.assertEquals

class GrantCopyTest {
    @Test fun `the Shell's photo and music step tells the owner what to do when Android asks`() {
        assertEquals("Allow access when Android asks.", StringsXml.getText(R.string.grants_shell_permissions_line))
    }

    @Test fun `the all files step names the switch on Android's all files access page`() {
        assertEquals("Turn on Allow access to manage all files.", StringsXml.getText(R.string.grants_shell_all_files_line))
    }

    @Test fun `the checking step shows only its title`() {
        assertEquals("Checking access", StringsXml.getText(R.string.grants_checking_title))
        assertEquals(false, "grants_checking_line" in StringsXml.texts)
    }

    @Test fun `no grant line says what the Shell is asking for`() {
        val talkingAboutTheApp = StringsXml.texts.filterKeys { it.startsWith("grants_") }.filterValues { "Receptor Code" in it.lowercase() }
        assertEquals(emptyMap(), talkingAboutTheApp)
    }

    @Test fun `the walk sends the owner to the screen that is really called Abilities`() {
        val screenTitle = StringsXml.getText(R.string.common_abilities)
        assertEquals("Abilities", screenTitle)
        assertEquals(
            "Finish setup any time from Abilities.",
            StringsXml.getText(R.string.grants_left_line).replace("%1\$s", screenTitle),
        )
    }

    @Test fun `the screen the walk names offers the walk back as Finish setting up`() {
        assertEquals("Finish setting up", StringsXml.getText(R.string.mode_finish))
    }

    @Test fun `the blocked permission line says what to do on the App info page`() {
        assertEquals(
            "Android won't ask again. On the next page, tap Permissions and allow it.",
            StringsXml.getText(R.string.abilities_wont_ask_again),
        )
        assertEquals(
            "Android won't ask again. On the next page, tap Permissions and allow %1\$s.",
            StringsXml.getText(R.string.grants_permissions_wont_ask_again),
        )
        assertEquals(
            "Android won't ask again. On the next page, tap Permissions, then Location, and choose Allow all the time.",
            StringsXml.getText(R.string.grants_background_location_wont_ask_again),
        )
        assertEquals("Allow %1\$s when Android asks.", StringsXml.getText(R.string.grants_permissions_line))
        assertEquals(R.string.abilities_wont_ask_again, GrantStepText.toText(GrantKind.RUNTIME_PERMISSIONS, isBlocked = true).line)
        assertEquals(R.string.grants_background_location_wont_ask_again, GrantStepText.toText(GrantKind.BACKGROUND_LOCATION, isBlocked = true).line)
    }

    private fun lineAt(sdkLevel: Int, kind: GrantKind): String =
        StringsXml.toTextsAt(sdkLevel).getValue(StringsXml.getNameOf(GrantStepText.toText(kind, isBlocked = false).line))

    @Test fun `the notification access step names Android's switch on every Android level`() {
        listOf(34, 35, 36, 37).forEach { assertEquals("Turn on Allow notification access.", lineAt(it, GrantKind.NOTIFICATION_ACCESS), "API $it") }
    }

    @Test fun `the usage access step names the switch the Android level shows`() {
        listOf(34, 35).forEach { assertEquals("Turn on Permit usage access.", lineAt(it, GrantKind.USAGE_ACCESS), "API $it") }
        listOf(36, 37).forEach { assertEquals("Turn on Permit access to app usage data.", lineAt(it, GrantKind.USAGE_ACCESS), "API $it") }
    }

    @Test fun `the accessibility step names the installed provider`() {
        listOf(34, 37).forEach { assertEquals("Choose Receptor Screen and turn it on.", lineAt(it, GrantKind.ACCESSIBILITY).format("Receptor Screen"), "API $it") }
    }

    @Test fun `Android 16 and later change only the usage access line`() {
        assertEquals(setOf("grants_usage_access_line"), StringsXml.textsFromApi36.keys)
    }
}
