package app.receptor.broker.phone

import android.content.pm.PackageManager
import app.receptor.broker.abilities.Abilities
import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import app.receptor.broker.modules.ReviewedGuide
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.DisposableHandle
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import receptor.core.abilities.AbilityId
import receptor.core.catchAndRecordFailureRethrowingCancellation
import receptor.core.cli.CommandFailure
import receptor.core.cli.Reason
import receptor.core.cli.Reasons
import receptor.core.modules.ModuleAbility
import receptor.core.modules.ModuleInterface.Standard
import receptor.core.modules.places.PlacesEvent
import receptor.core.modules.places.PlacesFence
import receptor.core.modules.places.PlacesRequest
import receptor.core.prefs.StoredKey.Family

internal data class PlaceKey(val connectionId: String, val name: String)

internal data class PlaceArea(val lat: Double, val lon: Double, val radiusM: Double)

internal data class PlacesPlan(
    val agents: Map<String, String>,
    val fences: Map<PlaceKey, PlaceArea>,
    val tracking: Map<String, Long>,
) {
    val keys = fences.keys.toList()

    fun request() = PlacesRequest(keys.mapIndexed { index, key ->
        val area = fences.getValue(key)
        PlacesFence(index + 1, area.lat, area.lon, area.radiusM)
    }, tracking.values.minOrNull())

    fun withChange(change: PlacesChange): PlacesPlan {
        if (change.connectionId !in agents) throw Reasons.fail(Reason.ABILITY_OFF, "Location is off for this agent.")
        return when (change) {
            is PlacesChange.Add -> copy(fences = fences + (change.key to change.area))
            is PlacesChange.Track -> copy(tracking = tracking + (change.connectionId to change.intervalMs))
        }
    }
}

internal sealed interface PlacesChange {
    val connectionId: String
    class Add(val key: PlaceKey, val area: PlaceArea) : PlacesChange {
        override val connectionId get() = key.connectionId
    }
    class Track(override val connectionId: String, val intervalMs: Long) : PlacesChange
}

internal class PlacesAccess(
    private val scope: CoroutineScope,
    private val read: () -> PlacesPlan?,
    private val watch: suspend (PlacesRequest, (PlacesEvent) -> Unit) -> Deferred<Unit>,
    private val disconnect: () -> Unit,
    private val save: (PlacesChange) -> Unit,
    private val record: (String, String?, PlacesEvent) -> Unit,
    private val failure: (String) -> Unit,
    private val refusal: () -> CommandFailure = ::backgroundLocationUnavailable,
) {
    constructor(app: BrokerApp) : this(
        app.scope, { readPlan(app) }, { args, receive -> app.moduleClient.watchPlaces(args, receive) },
        { app.moduleClient.disconnectPlaces() }, { change ->
            when (change) {
                is PlacesChange.Add -> with(change.area) {
                    Places.addFence(app, change.connectionId, change.key.name, lat, lon, radiusM)
                }
                is PlacesChange.Track -> app.db.writeForConnection(change.connectionId) {
                    app.db.save(Family.TRACK_EVERY_MS.toKey(change.connectionId), change.intervalMs.toString())
                }
            }
        },
        { id, name, event -> Places.record(app, id, name, event) }, BrokerLog::recordFailure,
        {
            if (app.modules.findEndpoint(Standard.PLACES) == null) backgroundLocationUnavailable()
            else Reasons.fail(Reason.ABILITY_OFF, "Location all the time is off for Receptor Places.",
                "Allow precise location all the time in Android settings for Receptor Places.")
        },
    )

    private class Watch(val plan: PlacesPlan, val ended: Deferred<Unit>, val epoch: Any, val token: Any) {
        lateinit var onEnd: DisposableHandle
    }

    @Volatile private var epoch = Any()

    fun invalidate() {
        epoch = Any()
        refresh()
    }

    private val lock = Mutex()
    private var current: Watch? = null
    private val mutableHasStopped = MutableStateFlow(false)
    val hasStopped: StateFlow<Boolean> = mutableHasStopped.asStateFlow()

    fun refresh() = scope.launch { lock.withLock { restore() } }

    suspend fun <T> remove(removeSaved: () -> T): T = lock.withLock {
        removeSaved().also { restore() }
    }

    suspend fun <T : PlacesChange> start(build: () -> T): T = lock.withLock {
        val version = epoch
        val before = read() ?: throw refusal()
        val change = build()
        val next = before.withChange(change)
        var saved = false
        try {
            replace(next, version)
            if (current?.ended?.isCompleted != false || read() != before || epoch !== version) throw backgroundLocationUnavailable()
            save(change)
            saved = true
            change
        } finally {
            if (!saved) {
                clear()
                refresh()
            }
        }
    }

    private suspend fun restore() {
        var success = false
        try {
            val version = epoch
            val plan = read()
            if (plan == null || plan.fences.isEmpty() && plan.tracking.isEmpty()) {
                clear()
            } else if (current?.epoch !== version || current?.plan != plan || current?.ended?.isCompleted != false) {
                replace(plan, version)
                if (epoch !== version || read() != plan) clear()
            }
            success = true
            mutableHasStopped.value = false
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            failure("Places watch unavailable")
            mutableHasStopped.value = true
        } finally {
            if (!success) clear()
        }
    }

    private fun clear() {
        current?.onEnd?.dispose()
        current = null
        disconnect()
    }

    private suspend fun replace(plan: PlacesPlan, version: Any) {
        current?.onEnd?.dispose()
        current = null
        val request = plan.request()
        if (epoch !== version) throw backgroundLocationUnavailable()
        val token = Any()
        val ended = watch(request) { event ->
            scope.launch {
                lock.withLock {
                    val active = current ?: return@withLock
                    if (active.token !== token || version !== epoch || active.ended.isCompleted) return@withLock
                    failure.catchAndRecordFailureRethrowingCancellation("Places event rejected") { deliver(active, event) }
                }
            }
        }
        if (ended.isCompleted || epoch !== version) throw backgroundLocationUnavailable()
        val registration = Watch(plan, ended, version, token)
        current = registration
        registration.onEnd = ended.invokeOnCompletion {
            scope.launch { lock.withLock { if (current === registration) restore() } }
        }
    }

    private fun deliver(watch: Watch, event: PlacesEvent) {
        val plan = watch.plan
        when (event) {
            is PlacesEvent.Crossing -> {
                val key = plan.keys.getOrNull(event.id - 1) ?: return
                val live = read() ?: return
                if (watch.epoch !== epoch || watch.ended.isCompleted) return
                if (live.agents[key.connectionId] == plan.agents[key.connectionId] && live.fences[key] == plan.fences[key]) {
                    record(key.connectionId, key.name, event)
                }
            }
            is PlacesEvent.Fix -> for ((id, interval) in plan.tracking) {
                val live = read() ?: return
                if (watch.epoch !== epoch || watch.ended.isCompleted) return
                if (live.agents[id] == plan.agents[id] && live.tracking[id] == interval) record(id, null, event)
            }
        }
    }

    companion object {
        fun hasAccess(app: BrokerApp): Boolean {
            val guide = ReviewedGuide.PLACES
            val provider = app.modules.findProvider(Standard.PLACES.version) ?: return false
            return provider.packageName == guide.provider && app.modules.isCurrentProvider(provider, Standard.PLACES.version) &&
                app.modules.findEndpoint(Standard.PLACES)?.approvedTier?.let { it >= ModuleAbility.Tier.ACT } == true &&
                app.packageManager.checkSignatures(app.packageName, guide.provider) == PackageManager.SIGNATURE_MATCH &&
                guide.hasLocationAccess(app.packageManager)
        }

        private fun readPlan(app: BrokerApp): PlacesPlan? {
            if (app.access.isPaused() || !hasAccess(app)) return null
            val agents = app.auth.connections().filter { connection ->
                val id = connection.id
                !app.agentPauses.isPaused(id) && app.auth.isSignedIn(id) && app.auth.connection(id)?.grant == connection.grant &&
                    app.findAgent(id)?.settings?.canAct == true && Abilities.toChoice(app.prefs, id, AbilityId.LOCATION).isOn
            }.associate { it.id to it.grant }
            val fences = buildMap {
                for (row in Places.fences(app.db)) {
                    if (row.connectionId !in agents) continue
                    val fence = BrokerLog.catchAndRecordFailure("Invalid saved place") {
                        PlacesFence(row.id, row.lat, row.lon, row.radius)
                    }.getOrNull() ?: continue
                    put(PlaceKey(row.connectionId, row.name), PlaceArea(fence.lat, fence.lon, fence.radiusM))
                }
            }
            return PlacesPlan(agents, fences, Places.trackingIntervals(app).filterKeys { it in agents })
        }
    }
}
