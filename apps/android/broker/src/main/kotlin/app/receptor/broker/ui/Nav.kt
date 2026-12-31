package app.receptor.broker.ui

import android.os.Bundle
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.receptor.broker.BrokerLog
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import receptor.core.FailureRecorder
import receptor.core.ReceptorJson
import receptor.core.abilities.AbilityId
import receptor.core.connect.ConnectStep
import receptor.core.nav.NavEntry
import receptor.core.nav.NavSnapshot
import receptor.core.nav.NavStack

@Serializable
sealed interface Route {
    @Serializable @SerialName("home")
    data object Home : Route

    @Serializable @SerialName("setup")
    data object Setup : Route

    @Serializable @SerialName("connections")
    data object Connections : Route

    @Serializable @SerialName("connection")
    data class Connection(val connectionId: String) : Route

    @Serializable @SerialName("connect")
    data class Connect(val step: ConnectStep = ConnectStep.Choose) : Route

    @Serializable @SerialName("reconnect_in_app")
    data class ReconnectInApp(val connectionId: String) : Route

    @Serializable @SerialName("add_relay")
    data class AddRelay(val link: String? = null, val isReceptor: Boolean = false) : Route

    @Serializable @SerialName("reach")
    data class Reach(val path: ReachPath) : Route

    @Serializable @SerialName("abilities")
    data object Abilities : Route

    @Serializable @SerialName("ability")
    data class Ability(val id: AbilityId) : Route

    @Serializable @SerialName("agent_ability")
    data class AgentAbility(val id: AbilityId, val connectionId: String) : Route

    @Serializable @SerialName("android_access")
    data class AndroidAccess(val id: AbilityId, val visit: Int) : Route

    @Serializable @SerialName("shared_photos")
    data object SharedPhotos : Route

    @Serializable @SerialName("shared_item")
    data class SharedItem(val itemId: String) : Route

    @Serializable @SerialName("file_request")
    data class FileRequest(val requestId: String) : Route

    @Serializable @SerialName("permission_request")
    data class PermissionRequest(val requestId: String) : Route

    @Serializable @SerialName("people")
    data object People : Route

    @Serializable @SerialName("hidden_apps")
    data object HiddenApps : Route

    @Serializable @SerialName("app_page")
    data class AppPage(val packageName: String) : Route

    @Serializable @SerialName("allowed_sites")
    data object AllowedSites : Route

    @Serializable @SerialName("never_allowed")
    data object NeverAllowed : Route

    @Serializable @SerialName("mode")
    data class Mode(val connectionId: String) : Route

    @Serializable @SerialName("custom")
    data class Custom(val connectionId: String) : Route

    @Serializable @SerialName("grant_walk")
    data class GrantWalk(val visit: Int) : Route

    @Serializable @SerialName("activity")
    data class Activity(val filter: String = "all", val connectionId: String? = null) : Route

    @Serializable @SerialName("settings")
    data object Settings : Route

    @Serializable @SerialName("module")
    data class Module(val packageName: String) : Route

    @Serializable @SerialName("updates")
    data object Updates : Route

    @Serializable @SerialName("diagnostics")
    data object Diagnostics : Route

    @Serializable @SerialName("connection_history")
    data object ConnectionHistory : Route

    @Serializable @SerialName("about")
    data object About : Route
}

internal fun Route.toSavedStateKey(): String = toString()

@Serializable
enum class ReachPath { TAILNET, PUBLIC }

internal val LocalIsPreviewBeneath = compositionLocalOf { false }

internal data class StackPage(val entry: NavEntry<Route>, val tab: MainTab?)

class Nav private constructor(
    private val stateHolder: MutableState<NavStack<Route>>,
    private val isReadOnly: Boolean,
) {
    constructor() : this(mutableStateOf(NavStack.initial(Route.Home)), isReadOnly = false)

    private var state: NavStack<Route>
        get() = stateHolder.value
        set(value) {
            if (!isReadOnly) stateHolder.value = value
        }

    internal var tabReselections by mutableIntStateOf(0)
        private set

    val entries: List<NavEntry<Route>> get() = state.entries
    val currentEntry: NavEntry<Route> get() = state.currentEntry
    val stack: List<Route> get() = state.routes
    val current: Route get() = state.current
    val back: Boolean get() = state.isBack
    val removedEntryIds: List<Long> get() = state.removedEntryIds

    internal val pages: List<StackPage>
        get() = state.entries.mapIndexed { depth, entry -> StackPage(entry, MainTab.find(entry.route, depth)) }

    internal fun asPreview(): Nav = if (isReadOnly) this else Nav(stateHolder, isReadOnly = true)

    fun canSystemBack(canLeaveSetup: Boolean): Boolean = state.canPop && (canLeaveSetup || current != Route.Setup)

    fun needsTerms(hasAccepted: Boolean, isServerAllowed: Boolean): Boolean =
        !hasAccepted && current != Route.Setup && (isServerAllowed || current != Route.Home)

    fun push(r: Route) { state = state.push(r) }

    internal fun openTab(tab: MainTab) {
        if (current == tab.route) tabReselections++ else reset(tab.route)
    }

    internal fun findUp(isTab: Boolean): (() -> Unit)? = if (isTab) null else ({ pop() })

    fun pushGrantWalk() {
        state = state.pushGrantWalk({ it is Route.GrantWalk }) { Route.GrantWalk(it) }
    }

    internal fun pushAndroidAccess(id: AbilityId) {
        state = state.pushAndroidAccess({ it is Route.AndroidAccess }) { Route.AndroidAccess(id, it) }
    }

    internal fun isInSetup(): Boolean = state.entries.any { it.route == Route.Setup }

    internal fun openHomeUnlessInSetup() {
        if (!isInSetup()) reset(Route.Home)
    }

    internal fun openFirstQuestion() {
        val page = stack.lastOrNull { it is Route.Connect && it.step is ConnectStep.AddClient }
        if (page == null) openHomeUnlessInSetup() else pushOrReturnTo(page)
    }

    internal fun leaveConnect() {
        if (isInSetup()) reset(Route.Home)
        else state = state.popWhile { it is Route.Connect }
    }

    fun hasClientStep(): Boolean = state.entries.any { val r = it.route; r == Route.Setup || r is Route.Connect && r.step.isClientStep }

    fun changeClient() {
        val picker = Route.Connect(ConnectStep.GatewayClient)
        if (picker in stack.takeLastWhile { it is Route.Connect }) pushOrReturnTo(picker)
        else replace(picker)
    }

    fun returnFromSignIn(destination: ConnectStep?) {
        if (isInSetup() && stack.none { it is Route.Connect && it.step.isAddressStep }) pushOrReturnTo(Route.Setup)
        else if (destination == null || !destination.isSignInDestination) pushAddress()
        else pushOrReturnTo(Route.Connect(destination))
    }

    fun pushAddress() {
        state = state.popToLastOrPush(
            match = { it is Route.Connect && it.step.isAddressStep },
            fallback = Route.Connect(ConnectStep.ManageAddress),
        )
    }

    fun pop(): Boolean {
        if (isReadOnly) return false
        val next = state.pop() ?: return false
        state = next
        return true
    }

    fun pushOrReturnTo(r: Route) { state = state.popToLastOrPush({ it == r }, r) }

    fun reset(r: Route) { state = state.reset(r) }

    fun replace(r: Route) { state = state.replace(r) }

    internal fun drainRemovedEntryIds(): List<Long> {
        if (isReadOnly) return emptyList()
        val (next, removed) = state.drainRemovedEntryIds()
        state = next
        return removed
    }

    internal fun saveToJson(): String = NavSnapshot.fromNavStack(state, ::encodeRoute).toJson()

    internal fun restoreFromJson(raw: String?, recordFailure: FailureRecorder): Boolean {
        if (isReadOnly || raw.isNullOrBlank()) return false
        val snapshot = NavSnapshot.parse(raw, recordFailure) ?: return false
        val restored = snapshot.toNavStack(Route.Home, ::decodeRoute, ::hasConsistentVisitCounters)
        if (restored == null) {
            recordFailure("Invalid saved navigation stack")
            return false
        }
        state = restored
        return true
    }

    fun saveState(outState: Bundle) {
        outState.putString(STATE_KEY, saveToJson())
    }

    fun restoreState(savedInstanceState: Bundle?): Boolean =
        restoreFromJson(savedInstanceState?.getString(STATE_KEY)) { BrokerLog.recordFailure(it) }

    companion object {
        private const val STATE_KEY = "receptor.nav.state"

        internal fun encodeRoute(route: Route): String = ReceptorJson.encodeToString(Route.serializer(), route)

        internal fun decodeRoute(raw: String): Route? =
            runCatching { ReceptorJson.decodeFromString(Route.serializer(), raw) }.getOrNull()

        private fun hasConsistentVisitCounters(stack: NavStack<Route>): Boolean = stack.entries.all { entry ->
            when (val r = entry.route) {
                is Route.GrantWalk -> r.visit in 1..stack.grantWalkVisits
                is Route.AndroidAccess -> r.visit in 1..stack.androidAccessVisits
                else -> true
            }
        }
    }
}
