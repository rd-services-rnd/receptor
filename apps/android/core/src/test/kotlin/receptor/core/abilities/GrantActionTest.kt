package receptor.core.abilities

import kotlin.test.Test
import kotlin.test.assertEquals

class GrantActionTest {
    private val contacts = "READ_CONTACTS"
    private val calendar = "READ_CALENDAR"
    private val sms = "READ_SMS"
    private val fine = "ACCESS_FINE_LOCATION"
    private val coarse = "ACCESS_COARSE_LOCATION"
    private val background = "ACCESS_BACKGROUND_LOCATION"

    private fun build(kind: GrantKind, permissions: List<String> = emptyList(), held: Set<String> = emptySet(), blocked: Set<String> = emptySet()) =
        GrantAction.build(kind, permissions, held, blocked)

    @Test
    fun `each step kind runs its own action`() {
        val media = listOf("READ_MEDIA_IMAGES", "READ_MEDIA_VIDEO")
        assertEquals(GrantAction.RequestPermissions(listOf(contacts)), build(GrantKind.RUNTIME_PERMISSIONS, listOf(contacts)))
        assertEquals(GrantAction.RequestPermissions(listOf(background)), build(GrantKind.BACKGROUND_LOCATION, listOf(background)))
        assertEquals(GrantAction.ChooseHealthData, build(GrantKind.HEALTH_CONNECT))
        assertEquals(GrantAction.InstallShell, build(GrantKind.INSTALL_SHELL))
        assertEquals(GrantAction.AskShellForPermissions(media), build(GrantKind.SHELL_PERMISSIONS, media))
        assertEquals(GrantAction.AskShellForAllFiles, build(GrantKind.SHELL_ALL_FILES))
        assertEquals(GrantAction.OpenAccessPage(GrantKind.NOTIFICATION_ACCESS), build(GrantKind.NOTIFICATION_ACCESS))
        assertEquals(GrantAction.OpenAccessPage(GrantKind.ACCESSIBILITY), build(GrantKind.ACCESSIBILITY))
        assertEquals(GrantAction.OpenAccessPage(GrantKind.USAGE_ACCESS), build(GrantKind.USAGE_ACCESS))
    }

    @Test
    fun `the batch asks for every permission that can still be asked when only some are blocked`() {
        assertEquals(
            GrantAction.RequestPermissions(listOf(contacts, sms)),
            build(GrantKind.RUNTIME_PERMISSIONS, listOf(contacts, calendar, sms), blocked = setOf(calendar)),
        )
    }

    @Test
    fun `the batch opens App info only when every missing permission is blocked`() {
        assertEquals(
            GrantAction.OpenAppInfo,
            build(GrantKind.RUNTIME_PERMISSIONS, listOf(contacts, calendar), blocked = setOf(contacts, calendar)),
        )
    }

    @Test
    fun `a permission that is already held is neither asked nor counted as blocked`() {
        assertEquals(
            GrantAction.RequestPermissions(listOf(calendar)),
            build(GrantKind.RUNTIME_PERMISSIONS, listOf(contacts, calendar), held = setOf(contacts), blocked = setOf(contacts)),
        )
        assertEquals(
            GrantAction.OpenAppInfo,
            build(GrantKind.RUNTIME_PERMISSIONS, listOf(fine, coarse), held = setOf(coarse), blocked = setOf(fine)),
        )
    }

    @Test
    fun `a batch with nothing missing asks for nothing`() {
        assertEquals(GrantAction.NothingToAsk, build(GrantKind.RUNTIME_PERMISSIONS, listOf(contacts), held = setOf(contacts)))
    }

    @Test
    fun `background location opens App info once it is blocked and is asked before that`() {
        assertEquals(GrantAction.OpenAppInfo, build(GrantKind.BACKGROUND_LOCATION, listOf(background), blocked = setOf(background)))
        assertEquals(GrantAction.RequestPermissions(listOf(background)), build(GrantKind.BACKGROUND_LOCATION, listOf(background), blocked = setOf(contacts)))
    }

    @Test
    fun `blocked permissions change no step that is not a permission request`() {
        val blocked = setOf(contacts, background)
        assertEquals(GrantAction.ChooseHealthData, build(GrantKind.HEALTH_CONNECT, blocked = blocked))
        assertEquals(GrantAction.OpenAccessPage(GrantKind.USAGE_ACCESS), build(GrantKind.USAGE_ACCESS, blocked = blocked))
        assertEquals(GrantAction.AskShellForPermissions(listOf(contacts)), build(GrantKind.SHELL_PERMISSIONS, listOf(contacts), blocked = blocked))
    }

    @Test
    fun `blocked notification permission opens notification settings when it is the only missing permission`() {
        val notifications = AskablePermissions.POST_NOTIFICATIONS
        assertEquals(
            GrantAction.OpenNotificationSettings,
            build(GrantKind.RUNTIME_PERMISSIONS, listOf(notifications), blocked = setOf(notifications)),
        )
        assertEquals(
            GrantAction.OpenNotificationSettings,
            build(GrantKind.RUNTIME_PERMISSIONS, listOf(contacts, notifications), held = setOf(contacts), blocked = setOf(notifications)),
        )
        assertEquals(
            GrantAction.OpenAppInfo,
            build(GrantKind.RUNTIME_PERMISSIONS, listOf(contacts, notifications), blocked = setOf(contacts, notifications)),
        )
    }

    @Test
    fun `silent refusal opens notification settings only when post notifications is the sole refused permission`() {
        val notifications = AskablePermissions.POST_NOTIFICATIONS
        assertEquals(GrantAction.OpenNotificationSettings, GrantAction.forBlockedPermissions(setOf(notifications)))
        assertEquals(GrantAction.OpenAppInfo, GrantAction.forBlockedPermissions(setOf(contacts)))
        assertEquals(GrantAction.OpenAppInfo, GrantAction.forBlockedPermissions(setOf(notifications, contacts)))
        assertEquals(GrantAction.OpenAppInfo, GrantAction.forBlockedPermissions(emptySet()))
    }
}
