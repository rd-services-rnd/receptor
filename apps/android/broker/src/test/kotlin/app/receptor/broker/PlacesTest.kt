package app.receptor.broker

import app.receptor.broker.phone.LocGeofenceAdd
import app.receptor.broker.phone.LocGeofenceList
import app.receptor.broker.phone.LocGeofenceRemove
import app.receptor.broker.phone.LocTrack
import app.receptor.broker.phone.PlacesAccess
import app.receptor.broker.phone.PlacesPlan
import app.receptor.broker.phone.backgroundLocationUnavailable
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import receptor.core.Exit
import receptor.core.cli.Caller
import receptor.core.cli.CommandRegistry
import receptor.core.cli.Gate
import receptor.core.cli.Tier
import receptor.core.modules.places.PlacesEvent
import receptor.core.modules.places.PlacesFence
import receptor.core.modules.places.PlacesRequest
import kotlin.test.assertContains
import sun.misc.Unsafe
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlacesTest {
    @Test fun commandsThatChangeWhatThePhoneWatchesAreActing() {
        val app = Unsafe::class.java.getDeclaredField("theUnsafe").let { field ->
            field.isAccessible = true
            (field.get(null) as Unsafe).allocateInstance(BrokerApp::class.java) as BrokerApp
        }
        assertEquals(
            mapOf("loc geofence add" to Tier.ACT, "loc geofence list" to Tier.READ, "loc geofence remove" to Tier.ACT, "loc track" to Tier.ACT),
            listOf(LocGeofenceAdd(app), LocGeofenceList(app), LocGeofenceRemove(app), LocTrack(app)).associate { it.name to it.tier },
        )
    }

    private class Fixture(scope: CoroutineScope) {
        var saved = PlacesPlan(mapOf("a" to "first", "b" to "second"), emptyMap(), emptyMap())
        var available = true
        var refuse = false
        var onWatch: suspend () -> Unit = {}
        var ended = CompletableDeferred<Unit>()
        val requests = mutableListOf<PlacesRequest>()
        val callbacks = mutableListOf<(PlacesEvent) -> Unit>()
        val records = mutableListOf<Pair<String, String?>>()
        val errors = mutableListOf<String>()
        val access = PlacesAccess(scope, { saved.takeIf { available } }, { args, receive ->
            requests.add(args)
            callbacks.add(receive)
            onWatch()
            if (refuse) throw backgroundLocationUnavailable()
            if (ended.isCompleted) ended = CompletableDeferred()
            ended
        }, { ended.complete(Unit) }, { saved = saved.withChange(it) }, { id, name, _ ->
            records.add(id to name)
        }, { errors.add(it) })

        private val registry = CommandRegistry({}, Gate { null }).apply {
            add(LocGeofenceAdd { access })
            add(LocTrack({ access }) { id -> access.remove { saved = saved.copy(tracking = saved.tracking - id) } })
        }

        suspend fun dispatch(id: String, vararg args: String, exit: Int = Exit.OK) {
            val io = ScreenCommandRoutingTest.RecordingIo()
            assertEquals(exit, registry.dispatch(listOf("loc") + args, Caller(id, "Agent", ""), io), io.errors.toString())
            if (exit == Exit.UNAVAILABLE) assertContains(io.errors.toString(), "background location")
        }
    }

    @Test fun missingProviderStillAllowsStoppingAndCannotStartNewWatches() = runBlocking {
        val f = Fixture(this)
        f.saved = f.saved.copy(tracking = mapOf("a" to 60000L, "b" to 120000L))
        f.available = false
        f.dispatch("a", "geofence", "add", "park", "--lat=1", "--lon=2", exit = Exit.UNAVAILABLE)
        f.dispatch("a", "track", exit = Exit.UNAVAILABLE)
        f.dispatch("a", "track", "--off")
        assertEquals(mapOf("b" to 120000L), f.saved.tracking)
        assertTrue(f.requests.isEmpty())
    }

    @Test fun refusedRegistrationOrLostAccessDoesNotSaveTheProposedWatch() = runBlocking {
        val f = Fixture(this)
        f.refuse = true
        f.dispatch("a", "geofence", "add", "park", "--lat=1", "--lon=2", exit = Exit.UNAVAILABLE)
        assertTrue(f.saved.fences.isEmpty())
        f.refuse = false
        f.onWatch = { f.available = false }
        f.dispatch("a", "track", exit = Exit.UNAVAILABLE)
        assertTrue(f.saved.tracking.isEmpty())
        assertTrue(f.ended.isCompleted)
    }

    @Test fun aSavedWatchThatCannotRestartShowsUntilItDoes() = runBlocking {
        val f = Fixture(this)
        f.dispatch("a", "track")
        assertFalse(f.access.hasStopped.value)
        f.refuse = true
        f.access.invalidate()
        f.access.refresh().join()
        assertTrue(f.access.hasStopped.value)
        f.refuse = false
        f.access.refresh().join()
        assertFalse(f.access.hasStopped.value)
    }

    @Test fun sameNamedFencesHaveDistinctRecipientsAndReplacedCallbacksAreIgnored() = runBlocking {
        val f = Fixture(this)
        for (id in listOf("a", "b")) f.dispatch(id, "geofence", "add", "park", "--lat=1", "--lon=2")
        assertEquals(listOf(PlacesFence(1, 1.0, 2.0, 150.0), PlacesFence(2, 1.0, 2.0, 150.0)), f.requests.last().fences)
        f.callbacks.first()(PlacesEvent.Crossing(1, true))
        f.callbacks.last()(PlacesEvent.Crossing(2, true))
        yield()
        assertEquals(listOf<Pair<String, String?>>("b" to "park"), f.records)
        f.saved = f.saved.copy(agents = mapOf("b" to "replacement"))
        f.callbacks.last()(PlacesEvent.Crossing(2, false))
        yield()
        assertEquals(1, f.records.size)
    }

    @Test fun rapidPauseAndResumeCannotReviveOldCallbacks() = runBlocking {
        val f = Fixture(this)
        f.dispatch("a", "geofence", "add", "park", "--lat=1", "--lon=2")
        val stale = f.callbacks.single()
        f.available = false
        f.access.invalidate()
        f.available = true
        stale(PlacesEvent.Crossing(1, true))
        f.access.refresh().join()
        f.callbacks.last()(PlacesEvent.Crossing(1, false))
        yield()
        assertEquals(listOf<Pair<String, String?>>("a" to "park"), f.records)
    }

    @Test fun concurrentUpdatesWaitForAcceptanceAndKeepBothAgents() = runBlocking {
        val f = Fixture(this)
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        f.onWatch = { started.complete(Unit); release.await() }
        val first = async { f.dispatch("a", "track", "--every=2m") }
        started.await()
        val second = async { f.dispatch("b", "track", "--every=1m") }
        yield()
        assertTrue(f.saved.tracking.isEmpty())
        assertEquals(1, f.requests.size)
        release.complete(Unit)
        first.await()
        second.await()
        assertEquals(mapOf("a" to 120000L, "b" to 60000L), f.saved.tracking)
        assertEquals(60000L, f.requests.last().everyMs)
    }

    @Test fun onlyCurrentTrackingAgentsReceiveFixesAndReconnectRestoresSavedWork() = runBlocking {
        val f = Fixture(this)
        f.dispatch("a", "track", "--every=1m")
        f.dispatch("b", "track", "--every=2m")
        assertEquals(60000L, f.requests.last().everyMs)
        val fix = PlacesEvent.Fix(1.0, 2.0, 3L, null, null, null, null, null)
        f.saved = f.saved.copy(agents = mapOf("b" to "second"), tracking = mapOf("b" to 120000L))
        f.callbacks.last()(fix)
        yield()
        assertEquals(listOf<Pair<String, String?>>("b" to null), f.records)
        f.available = false
        f.access.refresh().join()
        assertTrue(f.ended.isCompleted)
        f.available = true
        f.access.refresh().join()
        assertEquals(120000L, f.requests.last().everyMs)
        val old = f.callbacks.last()
        f.ended.complete(Unit)
        yield()
        old(fix)
        f.callbacks.last()(fix)
        yield()
        assertEquals(2, f.records.size)
    }
}
