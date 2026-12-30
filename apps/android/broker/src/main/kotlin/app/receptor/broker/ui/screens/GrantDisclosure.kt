package app.receptor.broker.ui.screens

import android.Manifest.permission
import android.content.pm.PackageManager
import androidx.compose.runtime.remember
import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import receptor.core.modules.ModuleInterface.Standard
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.receptor.broker.abilities.Abilities
import app.receptor.broker.abilities.GrantStepText
import app.receptor.broker.health.HealthRecordTypes
import app.receptor.broker.R
import app.receptor.uikit.sheet.ConfirmSheet
import app.receptor.uikit.sheet.SheetAction
import app.receptor.uikit.sheet.SheetLead
import receptor.core.abilities.AbilityId
import receptor.core.abilities.AskablePermissions
import receptor.core.abilities.GrantKind
import receptor.core.abilities.GrantStep

internal fun disclosureProvider(kind: GrantKind): Standard? = when (kind) {
    GrantKind.ACCESSIBILITY -> Standard.SCREEN
    GrantKind.TEXTS_PERMISSIONS -> Standard.TEXTS
    else -> null
}

private fun findDisclosure(app: BrokerApp, provider: Standard): String? {
    val pkg = app.modules.findEndpoint(provider)?.pkg ?: return null
    val pm = app.packageManager
    return BrokerLog.catchAndRecordFailure("Module disclosure unavailable") {
        pm.getApplicationInfo(pkg.packageName, PackageManager.ApplicationInfoFlags.of(0))
            .loadDescription(pm)?.toString()?.takeIf { it.isNotBlank() }
    }.getOrNull()
}

internal fun disclosureLines(step: GrantStep, chosen: Set<AbilityId>): List<Int> = when (step.kind) {
    GrantKind.NOTIFICATION_ACCESS -> listOf(notificationAccessLine(chosen))
    GrantKind.HEALTH_CONNECT -> listOf(if (HealthRecordTypes.isReadingOnly(step.permissions)) R.string.disclosure_health_read else R.string.disclosure_health)
    GrantKind.ACCESSIBILITY, GrantKind.TEXTS_PERMISSIONS -> emptyList()
    GrantKind.USAGE_ACCESS -> listOf(R.string.disclosure_usage)
    GrantKind.SHELL_ALL_FILES -> listOf(R.string.disclosure_files)
    GrantKind.SHELL_PERMISSIONS -> mediaLines(step.permissions)
    GrantKind.RUNTIME_PERMISSIONS -> runtimeLines(step.permissions)
    GrantKind.INSTALL_SHELL, GrantKind.BACKGROUND_LOCATION -> emptyList()
}

private fun notificationAccessLine(chosen: Set<AbilityId>): Int =
    if (AbilityId.PLAYBACK in chosen && AbilityId.NOTIFICATIONS !in chosen) R.string.disclosure_playback else R.string.disclosure_notifications

private fun runtimeLines(permissions: List<String>) = buildList {
    val contacts = permission.READ_CONTACTS in permissions
    val calendar = permission.READ_CALENDAR in permissions
    when {
        contacts && calendar -> add(R.string.disclosure_contacts_calendar)
        contacts -> add(R.string.disclosure_contacts)
        calendar -> add(R.string.disclosure_calendar)
    }
    val changesContacts = permission.WRITE_CONTACTS in permissions
    val changesEvents = permission.WRITE_CALENDAR in permissions
    when {
        changesContacts && changesEvents -> add(R.string.disclosure_change_contacts_events)
        changesContacts -> add(R.string.disclosure_change_contacts)
        changesEvents -> add(R.string.disclosure_change_events)
    }
    if (permission.ACCESS_FINE_LOCATION in permissions || permission.ACCESS_COARSE_LOCATION in permissions) add(R.string.disclosure_location)
    if (permission.CAMERA in permissions) add(R.string.disclosure_camera)
    if (permission.POST_NOTIFICATIONS in permissions) add(R.string.disclosure_post)
    if (permissions.any { it == permission.READ_PHONE_STATE || it == permission.CALL_PHONE || it == permission.ANSWER_PHONE_CALLS }) {
        add(R.string.disclosure_calls)
    }
    if (permission.ACTIVITY_RECOGNITION in permissions) add(R.string.disclosure_activity)
    if (permissions.any(AskablePermissions::isHeartRateSensorPermission)) add(R.string.disclosure_heart)
    if (permission.BLUETOOTH_CONNECT in permissions) add(R.string.disclosure_nearby)
}

private fun mediaLines(permissions: List<String>): List<Int> {
    val images = permission.READ_MEDIA_IMAGES in permissions || permission.READ_MEDIA_VIDEO in permissions
    val audio = permission.READ_MEDIA_AUDIO in permissions
    return when {
        images && audio -> listOf(R.string.disclosure_photos_audio)
        images -> listOf(R.string.disclosure_photos)
        audio -> listOf(R.string.disclosure_audio)
        else -> emptyList()
    }
}

@Composable
internal fun GrantDisclosure(app: BrokerApp, step: GrantStep, onContinue: () -> Unit, onDismiss: () -> Unit) {
    val provider = disclosureProvider(step.kind)
    val message = remember(provider) { provider?.let { findDisclosure(app, it) } }
    val chosen = remember(step) { Abilities.listChosen(app) }
    val unavailable = provider != null && message == null
    ConfirmSheet(
        title = stringResource(GrantStepText.toText(step, false).title),
        action = if (unavailable) null else SheetAction(stringResource(R.string.setup_continue), SheetAction.Kind.PLAIN, onContinue),
        onDismiss = onDismiss,
    ) {
        if (unavailable) SheetLead(stringResource(R.string.disclosure_update))
        if (message != null) SheetLead(message)
        for (line in disclosureLines(step, chosen)) SheetLead(stringResource(line))
    }
}
