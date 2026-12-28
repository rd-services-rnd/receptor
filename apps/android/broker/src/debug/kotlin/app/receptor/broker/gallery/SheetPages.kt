package app.receptor.broker.gallery

import android.Manifest.permission
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import app.receptor.broker.BrokerApp
import app.receptor.broker.abilities.Abilities
import app.receptor.broker.agents.OwnerPermissions
import app.receptor.broker.apps.listPickableApps
import app.receptor.broker.ui.AppPickerSheet
import app.receptor.uikit.sheet.ConfirmDialog
import app.receptor.uikit.sheet.ConfirmSheet
import app.receptor.uikit.page.Group
import app.receptor.uikit.page.ListRow
import app.receptor.uikit.page.Para
import app.receptor.uikit.sheet.Sheet
import app.receptor.uikit.sheet.SheetAction
import app.receptor.uikit.sheet.SheetFields
import app.receptor.uikit.sheet.SheetLead
import app.receptor.uikit.sheet.SheetTitle
import app.receptor.uikit.sheet.SheetWarning
import app.receptor.broker.ui.rememberFingerprint
import app.receptor.broker.ui.screens.GrantDisclosure
import app.receptor.broker.ui.screens.HideAppsSheet
import app.receptor.broker.ui.screens.ShareAbilitySheet
import app.receptor.broker.ui.screens.agent.DisconnectAllSheet
import app.receptor.broker.ui.screens.home.PauseSheet
import receptor.core.abilities.AbilityId
import receptor.core.abilities.GrantKind
import receptor.core.abilities.GrantStep

internal fun listSheetPages(): List<GalleryPage> = listOf(
    GalleryPage("sheet-plain") { PlainSheet() },
    GalleryPage("sheet-confirm") { FingerprintSheet() },
    GalleryPage("sheet-destructive") { DestructiveSheet() },
    GalleryPage("sheet-close-only") { CloseOnlySheet() },
    GalleryPage("dialog-confirm") { PlainDialog() },
    GalleryPage("dialog-destructive") { DestructiveDialog() },
    GalleryPage("dialog-close-only") { CloseOnlyDialog() },
    GalleryPage("sheet-fingerprint-problem") { FingerprintProblemSheet() },
    GalleryPage("sheet-app-picker") { LoadedAppPicker() },
    GalleryPage("sheet-hide-apps") { HideApps() },
    GalleryPage("sheet-pause") { PauseAgents() },
    GalleryPage("sheet-disconnect") { DisconnectAgents() },
    GalleryPage("sheet-grant-contacts") { GrantContacts() },
    GalleryPage("sheet-share-from-agent") { ShareFromAgent() },
)

@Composable
internal fun Beneath(sheet: @Composable () -> Unit) {
    Board { Para(LONG_TEXT) }
    sheet()
}

@Composable
private fun PlainSheet() = Beneath {
    Sheet({}) {
        SheetTitle("Plain sheet")
        Group { item { ListRow("A row in a sheet", onClick = {}) } }
    }
}

@Composable
private fun FingerprintSheet() = Beneath {
    ConfirmSheet("Turn this on?", SheetAction("Turn on", SheetAction.Kind.FINGERPRINT) {}, {}) {
        SheetLead(LONG_TEXT)
        SheetWarning("Check this first", LONG_TEXT)
        SheetFields(listOf("Agent" to "Example Agent", "Ability" to "Contacts"))
    }
}

@Composable
private fun DestructiveSheet() = Beneath {
    ConfirmSheet("Remove this?", SheetAction("Remove", SheetAction.Kind.DESTRUCTIVE) {}, {}, actionNote = "This can’t be undone.") {
        SheetLead(LONG_TEXT)
    }
}

@Composable
private fun CloseOnlySheet() = Beneath {
    ConfirmSheet(null, null, {}, dismissText = "Close") { SheetWarning("Nothing can be changed here") }
}

@Composable
private fun PlainDialog() = Beneath {
    ConfirmDialog("Leave this page?", LONG_TEXT, SheetAction("Leave", SheetAction.Kind.PLAIN) {}, {}, dismissText = "Keep editing")
}

@Composable
private fun DestructiveDialog() = Beneath {
    ConfirmDialog("Remove this?", LONG_TEXT, SheetAction("Remove", SheetAction.Kind.DESTRUCTIVE) {}, {})
}

@Composable
private fun CloseOnlyDialog() = Beneath {
    ConfirmDialog(null, LONG_TEXT, null, {}, dismissText = "Close")
}

@Composable
private fun FingerprintProblemSheet() = Beneath {
    val fingerprint = rememberFingerprint()
    LaunchedEffect(fingerprint) { fingerprint.ask("Gallery") {} }
}

@Composable
private fun LoadedAppPicker() = Beneath {
    val app = BrokerApp.of(LocalContext.current)
    val apps = remember { listPickableApps(app) }
    AppPickerSheet("Choose an app", apps, emptySet(), {}, { _, _ -> })
}

@Composable
private fun HideApps() = Beneath {
    val app = BrokerApp.of(LocalContext.current)
    HideAppsSheet(remember { listPickableApps(app) }, {}) {}
}

@Composable
private fun PauseAgents() = Beneath {
    val app = BrokerApp.of(LocalContext.current)
    PauseSheet(app, app.auth.connections(), emptyMap(), emptySet(), tick = 0) {}
}

@Composable
private fun DisconnectAgents() = Beneath {
    val app = BrokerApp.of(LocalContext.current)
    DisconnectAllSheet(app, app.auth.connections()) {}
}

@Composable
private fun GrantContacts() = Beneath {
    val app = BrokerApp.of(LocalContext.current)
    val permissions = listOf(permission.READ_CONTACTS, permission.WRITE_CONTACTS, permission.READ_CALENDAR, permission.WRITE_CALENDAR)
    GrantDisclosure(app, GrantStep(GrantKind.RUNTIME_PERMISSIONS, permissions), onContinue = {}) {}
}

@Composable
private fun ShareFromAgent() = Beneath {
    val app = BrokerApp.of(LocalContext.current)
    val ability = remember { requireNotNull(Abilities.find(AbilityId.NOTIFICATIONS, app.features)) }
    val agents = remember { OwnerPermissions.listAgents(app) }
    ShareAbilitySheet(ability, agents, openedFor = GalleryAgents.SIGNED_IN, isAgentOn = { false }, onDismiss = {}) {}
}
