package receptor.core.screen

import receptor.core.Clock
import receptor.core.apps.SystemPackages
import receptor.core.policy.RecentCodes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ScreenShotContentTest {
    private val ui = SystemPackages.SYSTEM_UI
    private val hidden = HiddenNotificationText.Known(listOf("Bank", "You paid Sam £40", " "))
    private val noCodes = RecentCodes(Clock { 0L })
    private val maps = ScreenWindowText("com.maps", isActive = true, isLauncher = false, texts = listOf("Turn left", "200 m"))
    private val statusBar = ScreenWindowText(ui, isActive = false, isLauncher = false, texts = listOf("10:42", "85%", "Bank notification: You paid Sam £40"))
    private val hiddenLabels = setOf("Bank")

    private fun verdict(vararg windows: ScreenWindowText, notifications: HiddenNotificationText = hidden, codes: RecentCodes = noCodes) =
        ScreenShotContent.toVerdict(windows.toList(), notifications, codes, hiddenLabels)

    @Test fun `Recents showing a hidden app's task is refused`() {
        val recents = ScreenWindowText("com.launcher", isActive = true, isLauncher = true, texts = listOf("Maps", "Bank", "Clear all"))
        assertEquals(ScreenShotContent.Verdict.SHOWS_HIDDEN_APP, verdict(recents))
    }

    @Test fun `a Recents card whose description is exactly a hidden app's name is refused`() {
        val cardDescriptions = listOf("Messages", "Bank")
        val recents = ScreenWindowText("com.launcher", isActive = true, isLauncher = true, texts = cardDescriptions)
        assertEquals(ScreenShotContent.Verdict.SHOWS_HIDDEN_APP, verdict(recents))
    }

    @Test fun `a hidden app's name inside other launcher text doesn't refuse`() {
        val home = ScreenWindowText("com.launcher", isActive = true, isLauncher = true, texts = listOf("Maps", "Bank holiday on Monday"))
        assertEquals(ScreenShotContent.Verdict.CLEAR, verdict(home))
    }

    @Test fun `an app window naming a hidden app doesn't refuse`() {
        val notes = ScreenWindowText("com.notes", isActive = true, isLauncher = false, texts = listOf("Bank"))
        assertEquals(ScreenShotContent.Verdict.CLEAR, verdict(notes))
    }

    @Test fun `a heads-up one-time code is refused`() {
        val banner = ScreenWindowText(ui, isActive = false, isLauncher = false, texts = listOf("Messages", "Your verification code is 482913"))
        assertEquals(ScreenShotContent.Verdict.SHOWS_CODE, verdict(maps, banner))
    }

    @Test fun `a code seen recently is refused even without a hint word beside it`() {
        val codes = RecentCodes(Clock { 0L }).apply { see("Your verification code is 482913") }
        val keyboard = ScreenWindowText("com.keyboard", isActive = false, isLauncher = false, texts = listOf("482913"))
        assertEquals(ScreenShotContent.Verdict.SHOWS_CODE, verdict(maps, keyboard, codes = codes))
    }

    @Test fun `a hidden app's notification in the shade or a heads-up is refused`() {
        val shade = ScreenWindowText(ui, isActive = true, isLauncher = false, texts = listOf("Bank", "You paid Sam £40"))
        assertEquals(ScreenShotContent.Verdict.SHOWS_HIDDEN_NOTIFICATION, verdict(shade))
    }

    @Test fun `a hidden app's icon in the status bar doesn't refuse, since its text isn't in the pixels`() {
        assertEquals(ScreenShotContent.Verdict.CLEAR, verdict(maps, statusBar))
    }

    @Test fun `hidden text matters only in the system UI`() {
        val notes = ScreenWindowText("com.notes", isActive = true, isLauncher = false, texts = listOf("Bank"))
        assertEquals(ScreenShotContent.Verdict.CLEAR, verdict(notes, statusBar))
    }

    @Test fun `without notification access, a system UI screen in front is refused`() {
        val shade = ScreenWindowText(ui, isActive = true, isLauncher = false, texts = listOf("10:42"))
        assertEquals(ScreenShotContent.Verdict.NOTIFICATIONS_UNREADABLE, verdict(shade, notifications = HiddenNotificationText.Unknown))
        assertEquals(ScreenShotContent.Verdict.CLEAR, verdict(maps, statusBar, notifications = HiddenNotificationText.Unknown))
    }

    @Test fun `a dump drops system UI elements that mention hidden text, and nothing elsewhere`() {
        assertTrue(hidden.isMentionedIn(ui, "Bank notification: You paid Sam £40"))
        assertFalse(hidden.isMentionedIn("com.notes", "Bank"))
        assertFalse(hidden.isMentionedIn(ui, "10:42"))
        assertFalse(HiddenNotificationText.Known(listOf("", "  ")).isMentionedIn(ui, "anything"))
        assertFalse(hidden.isMentionedIn(ui, null))
    }

    @Test fun `without notification access, only the system UI is unreadable`() {
        assertTrue(HiddenNotificationText.Unknown.isUnreadableIn(ui))
        assertFalse(HiddenNotificationText.Unknown.isUnreadableIn("com.maps"))
        assertFalse(hidden.isUnreadableIn(ui))
    }
}
