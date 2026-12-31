package app.receptor.broker.ui

import app.receptor.broker.ui.screens.connect.ReconnectInAppScreen
import app.receptor.uikit.page.MainNavigation
import app.receptor.uikit.page.PageWithMainNavigationPicture
import app.receptor.uikit.sheet.rememberResumeCount
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import app.receptor.broker.BrokerApp
import app.receptor.broker.ui.screens.HiddenAppsScreen
import app.receptor.broker.ui.screens.SetupConsent
import app.receptor.broker.ui.screens.setup.SetupScreen
import app.receptor.broker.ui.screens.setup.canLeaveSetup
import app.receptor.broker.ui.screens.setup.closeSetup
import app.receptor.broker.ui.screens.setup.startServer
import app.receptor.broker.ui.screens.abilities.AbilitiesScreen
import app.receptor.broker.ui.screens.abilities.AppPage
import app.receptor.broker.ui.screens.abilities.AbilityScreen
import app.receptor.broker.ui.screens.abilities.AllowedSitesScreen
import app.receptor.broker.ui.screens.abilities.AndroidAccessScreen
import app.receptor.broker.ui.screens.abilities.GrantWalkScreen
import app.receptor.broker.ui.screens.abilities.NeverAllowedScreen
import app.receptor.broker.ui.screens.abilities.PermissionRequestPage
import app.receptor.broker.ui.screens.activity.ActivityScreen
import app.receptor.broker.ui.screens.agent.ConnectionScreen
import app.receptor.broker.ui.screens.agent.ConnectionsScreen
import app.receptor.broker.ui.screens.agent.CustomScreen
import app.receptor.broker.ui.screens.agent.ModeScreen
import app.receptor.broker.ui.screens.agent.PeopleScreen
import app.receptor.broker.ui.screens.agent.ReachScreen
import app.receptor.broker.ui.screens.connect.AddRelay
import app.receptor.broker.ui.screens.connect.ConnectScreen
import app.receptor.broker.ui.screens.files.FileRequestPage
import app.receptor.broker.ui.screens.files.SharedItemPage
import app.receptor.broker.ui.screens.files.SharedPhotosPage
import app.receptor.broker.ui.screens.home.HomeScreen
import app.receptor.broker.ui.screens.module.ModuleScreen
import app.receptor.broker.ui.screens.settings.AboutScreen
import app.receptor.broker.ui.screens.settings.ConnectionHistoryScreen
import app.receptor.broker.ui.screens.settings.DiagnosticsScreen
import app.receptor.broker.ui.screens.settings.SettingsScreen
import app.receptor.broker.ui.screens.settings.UpdatesScreen

@Composable
fun App(app: BrokerApp, nav: Nav, tick: Long) {
    val saved = rememberSaveableStateHolder()
    val canGoBack = remember(tick, nav.currentEntry) { nav.canSystemBack(canLeaveSetup = canLeaveSetup(app)) }
    var hasAccepted by remember(app, tick, nav.currentEntry) { mutableStateOf(app.prefs.hasAcceptedTerms) }
    if (nav.needsTerms(hasAccepted, isServerAllowed = app.prefs.setupDone)) {
        BackHandler(enabled = canGoBack) { nav.pop() }
        val up = if (canGoBack) ({ nav.pop(); Unit }) else null
        SetupConsent(isWithoutAccount = nav.isInSetup(), up) {
            app.prefs.acceptTerms()
            if (nav.isInSetup()) startServer(app)
            hasAccepted = true
        }
        return
    }
    OpenWaitingSignIn(app, tick)
    val previewNav = remember(nav) { nav.asPreview() }
    val removedIds = nav.removedEntryIds
    val resumed = rememberResumeCount()
    LaunchedEffect(resumed) { if (resumed > 0) app.modules.rescan() }
    PageStack(
        nav.pages,
        getKey = { it.entry.toSavedStateKey() },
        saved,
        canGoBack = canGoBack,
        onBack = { if (nav.current == Route.Setup) closeSetup(app, nav) else nav.pop() },
        isFading = { from, to -> nav.back || from.tab != null && to.tab != null },
        overlay = { transition, isDragging ->
            LaunchedEffect(removedIds, transition.isRunning, transition.currentState.entry.id, transition.targetState.entry.id) {
                if (removedIds.isEmpty() || transition.isRunning) return@LaunchedEffect
                nav.drainRemovedEntryIds().forEach { id -> saved.removeState(id.toString()) }
            }
            val tab = transition.targetState.tab
            if (tab != null && transition.currentState.tab != null && !isDragging) {
                MainNavigation(tab.toItems()) { nav.openTab(MainTab.entries[it]) }
            }
        },
    ) { page -> PageScreen(app, if (LocalIsPreviewBeneath.current) previewNav else nav, page, tick) }
}

@Composable
private fun PageScreen(app: BrokerApp, nav: Nav, page: StackPage, tick: Long) {
    val route = page.entry.route
    if (page.tab == null) Screen(app, nav, route, isTab = false, tick)
    else PageWithMainNavigationPicture(page.tab.toItems()) { Screen(app, nav, route, isTab = true, tick) }
}

@Composable
private fun Screen(app: BrokerApp, nav: Nav, route: Route, isTab: Boolean, tick: Long) {
    when (route) {
        Route.Home -> HomeScreen(app, nav, tick)
        Route.Setup -> SetupScreen(app, nav, tick)
        Route.Connections -> ConnectionsScreen(app, nav, tick)
        is Route.Connection -> ConnectionScreen(app, nav, route.connectionId, tick)
        is Route.Connect -> ConnectScreen(app, nav, route.step, tick)
        is Route.ReconnectInApp -> ReconnectInAppScreen(app, nav, route.connectionId, tick)
        is Route.AddRelay -> AddRelay(app, nav, route, tick)
        is Route.Reach -> ReachScreen(app, nav, route.path, tick)
        Route.Abilities -> AbilitiesScreen(app, nav, isTab, tick)
        is Route.Ability -> AbilityScreen(app, nav, route.id, tick)
        is Route.AgentAbility -> AbilityScreen(app, nav, route.id, tick, route.connectionId)
        is Route.AndroidAccess -> AndroidAccessScreen(app, nav, route.id, tick)
        Route.SharedPhotos -> SharedPhotosPage(app, nav, tick)
        is Route.SharedItem -> SharedItemPage(app, nav, route.itemId, tick)
        is Route.FileRequest -> FileRequestPage(app, nav, route.requestId, tick)
        is Route.PermissionRequest -> PermissionRequestPage(app, nav, route.requestId, tick)
        Route.People -> PeopleScreen(app, nav, tick)
        Route.HiddenApps -> HiddenAppsScreen(app, nav, tick)
        is Route.AppPage -> AppPage(app, nav, route.packageName, tick)
        Route.AllowedSites -> AllowedSitesScreen(app, nav, tick)
        Route.NeverAllowed -> NeverAllowedScreen(app, nav, tick)
        is Route.Mode -> ModeScreen(app, nav, route.connectionId, tick)
        is Route.Custom -> CustomScreen(app, nav, route.connectionId, tick)
        is Route.GrantWalk -> GrantWalkScreen(app, nav, tick)
        is Route.Activity -> ActivityScreen(app, nav, route.filter, route.connectionId, isTab, tick)
        Route.Settings -> SettingsScreen(app, nav, tick)
        is Route.Module -> ModuleScreen(app, nav, route.packageName, tick)
        Route.Updates -> UpdatesScreen(nav, tick)
        Route.Diagnostics -> DiagnosticsScreen(app, nav, tick)
        Route.ConnectionHistory -> ConnectionHistoryScreen(app, nav)
        Route.About -> AboutScreen(nav, tick)
    }
}
