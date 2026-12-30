package app.receptor.broker.ui

import app.receptor.broker.ui.screens.connect.ReconnectInAppScreen
import app.receptor.uikit.page.MainNavigation
import app.receptor.uikit.page.PageWithMainNavigationPicture
import app.receptor.uikit.sheet.rememberResumeCount
import app.receptor.uikit.theme.ReceptorTheme
import app.receptor.uikit.theme.fadeMotion
import app.receptor.uikit.theme.moveMotion
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.receptor.broker.BrokerApp
import kotlin.coroutines.cancellation.CancellationException
import app.receptor.broker.ui.screens.HiddenAppsScreen
import app.receptor.broker.ui.screens.SetupConsent
import app.receptor.broker.ui.screens.setup.SetupScreen
import app.receptor.broker.ui.screens.setup.finishSetup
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
    val reduce = ReceptorTheme.reduceMotion
    val fade = fadeMotion<Float>()
    val move = moveMotion<IntOffset>()
    val saved = rememberSaveableStateHolder()
    val isSetupDone = remember(tick, nav.currentEntry) { app.prefs.setupDone }
    var hasAccepted by remember(app, tick, nav.currentEntry) { mutableStateOf(app.prefs.hasAcceptedTerms) }
    if (!hasAccepted && nav.current != Route.Setup) {
        BackHandler(enabled = nav.canSystemBack(isSetupDone)) { nav.pop() }
        val up = if (nav.canSystemBack(isSetupDone)) ({ nav.pop(); Unit }) else null
        SetupConsent(isWithoutAccount = nav.isInSetup(), up) {
            app.prefs.acceptTerms()
            if (nav.isInSetup()) finishSetup(app)
            hasAccepted = true
        }
        return
    }
    OpenWaitingSignIn(app, tick)
    val previewNav = remember(nav) { nav.asPreview() }
    val transition = updateTransition(nav.pages.last(), label = "screen")
    val removedIds = nav.removedEntryIds
    LaunchedEffect(removedIds, transition.isRunning, transition.currentState.entry.id, transition.targetState.entry.id) {
        if (removedIds.isEmpty() || transition.isRunning) return@LaunchedEffect
        nav.drainRemovedEntryIds().forEach { id -> saved.removeState(id.toString()) }
    }
    var backProgress by remember { mutableFloatStateOf(0f) }
    var backCommitProgress by remember { mutableFloatStateOf(0f) }
    var skipNextBackTransition by remember { mutableStateOf(false) }
    LaunchedEffect(transition.targetState) {
        if (skipNextBackTransition) skipNextBackTransition = false
    }
    val resumed = rememberResumeCount()
    LaunchedEffect(resumed) { if (resumed > 0) app.modules.rescan() }
    PredictiveBackHandler(enabled = nav.canSystemBack(isSetupDone)) { events ->
        var committed = false
        try {
            events.collect { backProgress = it.progress }
            committed = true
            if (backProgress > 0f && !reduce) {
                animate(0f, 1f, animationSpec = fade) { value, _ -> backCommitProgress = value }
            }
        } catch (e: CancellationException) {
            throw e
        } finally {
            if (committed) {
                skipNextBackTransition = backProgress > 0f && !reduce
                nav.pop()
            }
            backProgress = 0f
            backCommitProgress = 0f
        }
    }
    Box(Modifier.fillMaxSize().background(ReceptorTheme.colors.bg)) {
        val beneath = if (backProgress > 0f) nav.pages.dropLast(1).lastOrNull() else null
        val isBeneathInTransition = beneath != null && transition.isRunning && transition.currentState.entry.id == beneath.entry.id
        if (beneath != null && !isBeneathInTransition) {
            CompositionLocalProvider(LocalIsPreviewBeneath provides true) {
                saved.SaveableStateProvider(beneath.entry.toSavedStateKey()) { PageScreen(app, previewNav, beneath, tick) }
            }
        }
        val p = backProgress
        val commit = backCommitProgress
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                if (p > 0f) {
                    translationX = p * 48.dp.toPx() + commit * 72.dp.toPx()
                    val scale = 1f - 0.08f * p
                    scaleX = scale
                    scaleY = scale
                    alpha = 1f - commit
                    shape = RoundedCornerShape((28 * p).dp)
                    clip = true
                }
            }.background(ReceptorTheme.colors.bg),
        ) {
            transition.AnimatedContent(
                transitionSpec = {
                    when {
                        skipNextBackTransition -> EnterTransition.None togetherWith ExitTransition.None
                        nav.back || initialState.tab != null && targetState.tab != null -> fadeIn(fade) togetherWith fadeOut(fade)
                        else -> (slideInHorizontally(move) { it / 4 } + fadeIn(fade)) togetherWith (slideOutHorizontally(move) { -it / 4 } + fadeOut(fade))
                    }
                },
                contentKey = { it.entry.id },
            ) { page ->
                saved.SaveableStateProvider(page.entry.toSavedStateKey()) { PageScreen(app, nav, page, tick) }
            }
        }
        val tab = transition.targetState.tab
        if (tab != null && transition.currentState.tab != null && backProgress == 0f) {
            MainNavigation(tab.toItems()) { nav.openTab(MainTab.entries[it]) }
        }
    }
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
