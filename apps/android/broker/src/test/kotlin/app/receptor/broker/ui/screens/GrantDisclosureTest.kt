package app.receptor.broker.ui.screens

import app.receptor.broker.StringsXml
import app.receptor.broker.health.HealthRecordTypes
import receptor.core.connect.FirstQuestion
import app.receptor.broker.ui.screens.connect.AskedAccess
import android.Manifest.permission
import app.receptor.broker.R
import receptor.core.abilities.AbilityId
import receptor.core.abilities.AskablePermissions
import receptor.core.abilities.GrantKind
import receptor.core.modules.ModuleInterface.Standard
import receptor.core.abilities.GrantStep
import kotlin.test.Test
import kotlin.test.assertEquals

class GrantDisclosureTest {
    private fun linesFor(step: GrantStep) = disclosureLines(step, chosen = emptySet())

    private fun runtime(vararg permissions: String) = linesFor(GrantStep(GrantKind.RUNTIME_PERMISSIONS, permissions.toList()))

    @Test fun `a batch names every use and combines related permissions once`() {
        assertEquals(
            listOf(R.string.disclosure_contacts_calendar, R.string.disclosure_location, R.string.disclosure_camera),
            runtime(permission.READ_CONTACTS, permission.READ_CALENDAR, permission.ACCESS_FINE_LOCATION, permission.ACCESS_COARSE_LOCATION, permission.CAMERA),
        )
        assertEquals(listOf(R.string.disclosure_calendar), runtime(permission.READ_CALENDAR))
        assertEquals(listOf(R.string.disclosure_contacts), runtime(permission.READ_CONTACTS))
    }

    @Test fun `changing contacts or events is disclosed apart from reading them`() {
        assertEquals(listOf(R.string.disclosure_change_contacts), runtime(permission.WRITE_CONTACTS))
        assertEquals(listOf(R.string.disclosure_change_events), runtime(permission.WRITE_CALENDAR))
        assertEquals(
            listOf(R.string.disclosure_contacts_calendar, R.string.disclosure_change_contacts_events),
            runtime(permission.READ_CONTACTS, permission.READ_CALENDAR, permission.WRITE_CONTACTS, permission.WRITE_CALENDAR),
        )
    }

    @Test fun `notification delivery and access have different disclosures`() {
        assertEquals(listOf(R.string.disclosure_post), runtime(permission.POST_NOTIFICATIONS))
        assertEquals(listOf(R.string.disclosure_notifications), linesFor(GrantStep(GrantKind.NOTIFICATION_ACCESS)))
    }

    @Test fun `playback alone says why it needs notification access`() {
        val access = GrantStep(GrantKind.NOTIFICATION_ACCESS)
        assertEquals(listOf(R.string.disclosure_playback), disclosureLines(access, setOf(AbilityId.PLAYBACK)))
        for (chosen in listOf(setOf(AbilityId.NOTIFICATIONS), setOf(AbilityId.PLAYBACK, AbilityId.NOTIFICATIONS))) {
            assertEquals(listOf(R.string.disclosure_notifications), disclosureLines(access, chosen))
        }
    }

    @Test fun `health and module permissions get their own explanations`() {
        assertEquals(Standard.SCREEN, disclosureProvider(GrantKind.ACCESSIBILITY))
        assertEquals(Standard.TEXTS, disclosureProvider(GrantKind.TEXTS_PERMISSIONS))
        assertEquals(listOf(R.string.disclosure_health), linesFor(GrantStep(GrantKind.HEALTH_CONNECT)))
        assertEquals(listOf(R.string.disclosure_health_read), linesFor(GrantStep(GrantKind.HEALTH_CONNECT, HealthRecordTypes.readPermissions().toList())))
        assertEquals(listOf(R.string.disclosure_usage), linesFor(GrantStep(GrantKind.USAGE_ACCESS)))
        assertEquals(emptyList(), linesFor(GrantStep.INSTALL_SHELL))
    }

    @Test fun `both Android sensor permission versions explain heart rate access`() {
        for (level in listOf(35, 36)) {
            assertEquals(listOf(R.string.disclosure_heart), runtime(AskablePermissions.getHeartRateSensorPermission(level)))
        }
    }

    @Test fun `audio is disclosed only when requested`() {
        val photos = GrantStep(GrantKind.SHELL_PERMISSIONS, listOf(permission.READ_MEDIA_IMAGES, permission.READ_MEDIA_VIDEO))
        assertEquals(listOf(R.string.disclosure_photos), linesFor(photos))
        assertEquals(listOf(R.string.disclosure_photos_audio), linesFor(photos.copy(permissions = photos.permissions + permission.READ_MEDIA_AUDIO)))
        assertEquals(listOf(R.string.disclosure_audio), linesFor(photos.copy(permissions = listOf(permission.READ_MEDIA_AUDIO))))
    }

    @Test fun `a page that asks for access itself says what is read, by whom, and takes a clear yes`() {
        assertEquals(
            listOf("Let Receptor read your steps?", "Step counts only", "Read only. You choose later whether to share them with %1\$s.", "We never sell health data or use it for ads."),
            (AskedAccess.STEPS.run { listOf(title, scope, disclosure) } + AskedAccess.STEPS.alsoTold).map(StringsXml::getText),
        )
        assertEquals(
            listOf("Let Receptor see your screen time?", "App usage", "Unlock times, apps you open and time spent in each."),
            (AskedAccess.SCREEN_TIME.run { listOf(title, scope, disclosure) } + AskedAccess.SCREEN_TIME.alsoTold).map(StringsXml::getText),
        )
        assertEquals(listOf("Agree and open Health Connect", "Agree and open Settings"), AskedAccess.entries.map { StringsXml.getText(it.agree) })
        assertEquals(R.string.abilities_request_separately, AskedAccess.SCREEN_TIME.separately)
    }

    @Test fun `the steps page asks Health Connect for steps and nothing else`() {
        assertEquals(GrantStep(GrantKind.HEALTH_CONNECT, listOf("android.permission.health.READ_STEPS")), AskedAccess.STEPS.toStep(FirstQuestion.RECENT_STEPS))
        assertEquals(GrantStep(GrantKind.USAGE_ACCESS), AskedAccess.SCREEN_TIME.toStep(FirstQuestion.SCREEN_TIME))
    }
}
