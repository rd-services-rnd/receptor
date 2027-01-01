package app.receptor.broker.gallery

import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import app.receptor.broker.BrokerApp
import app.receptor.broker.ui.App
import app.receptor.broker.ui.Nav
import app.receptor.broker.ui.Route
import app.receptor.broker.ui.screens.SetupConsent
import app.receptor.broker.ui.screens.settings.HealthPrivacyPage
import receptor.core.abilities.AbilityId
import receptor.core.connect.ConnectStep
import receptor.core.setup.PhoneLink
import receptor.core.setup.SetupAttempt
import receptor.core.setup.SetupFacts
import receptor.core.wire.Wire

object GalleryAgents {
    const val SIGNED_IN = "gallery-agent"
    const val SIGNED_OUT = "gallery-helper"
}

object GalleryPermissionRequests {
    const val REQUEST = "gallery-permission-request"
}

object GallerySharedFiles {
    const val FOLDER = "gallery-folder"
    const val REQUEST = "gallery-request"
}

internal fun listScreenPages(): List<GalleryPage> = listOf(
    GalleryPage("screen-consent") { SetupConsent(isWithoutAccount = true, onUp = {}) {} },
    GalleryPage("screen-health-privacy") { HealthPrivacyPage {} },
    GalleryPage("screen-setup") { SetupPageOf(SetupFacts(SetupAttempt(), PhoneLink.SIGNED_OUT)) },
    buildScreenPage("home", Route.Home),
    buildScreenPage("activity", Route.Activity()),
    buildScreenPage("connections", Route.Connections),
    buildScreenPage("agent", Route.Connection(GalleryAgents.SIGNED_IN)),
    buildScreenPage("agent-signed-out", Route.Connection(GalleryAgents.SIGNED_OUT)),
    buildScreenPage("mode", Route.Mode(GalleryAgents.SIGNED_IN)),
    buildScreenPage("custom", Route.Custom(GalleryAgents.SIGNED_IN)),
    buildScreenPage("address", Route.Connect(ConnectStep.ManageAddress)),
    buildScreenPage("connect-other-ways", Route.Connect(ConnectStep.OtherWays)),
    buildScreenPage("add-relay", Route.AddRelay()),
    buildScreenPage("use-receptor", Route.AddRelay(isReceptor = true)),
    buildScreenPage("abilities", Route.Abilities),
    buildScreenPage("ability", Route.Ability(AbilityId.CONTACTS)),
    buildScreenPage("camera", Route.Ability(AbilityId.CAMERA)),
    buildScreenPage("photos-and-files", Route.Ability(AbilityId.FILES)),
    buildScreenPage("shared-photos", Route.SharedPhotos),
    buildScreenPage("shared-folder", Route.SharedItem(GallerySharedFiles.FOLDER)),
    buildScreenPage("shared-item-removed", Route.SharedItem("gone")),
    buildScreenPage("file-request", Route.FileRequest(GallerySharedFiles.REQUEST)),
    buildScreenPage("file-request-ended", Route.FileRequest("gone")),
    buildScreenPage("permission-request", Route.PermissionRequest(GalleryPermissionRequests.REQUEST)),
    buildScreenPage("permission-request-ended", Route.PermissionRequest("gone")),
    buildScreenPage("android-access", Route.AndroidAccess(AbilityId.CONTACTS, visit = 0)),
    buildScreenPage("grant-walk", Route.GrantWalk(visit = 0)),
    buildScreenPage("people", Route.People),
    buildScreenPage("hidden-apps", Route.HiddenApps),
    buildScreenPage("app-page", Route.AppPage(Wire.BROKER_PACKAGE)),
    buildScreenPage("allowed-sites", Route.AllowedSites),
    buildScreenPage("risky-abilities", Route.NeverAllowed),
    buildScreenPage("settings", Route.Settings),
    buildScreenPage("updates", Route.Updates),
)

private fun buildScreenPage(name: String, route: Route) = GalleryPage("screen-$name") {
    val nav = remember { Nav().apply { reset(route) } }
    App(BrokerApp.of(LocalContext.current), nav, tick = 0)
}
