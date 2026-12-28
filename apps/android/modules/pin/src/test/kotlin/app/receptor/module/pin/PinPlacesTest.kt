package app.receptor.module.pin

import receptor.core.Ids
import receptor.core.modules.pin.PinLimits
import receptor.core.modules.pin.PinRefusal
import receptor.core.modules.pin.PinTarget
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PinPlacesTest {
    private var nowMs = 0L
    private var seed = 0
    private val places = PinPlaces({ nowMs }, Ids({ it.fill((seed++).toByte()) }, { 0 }))
    private val record = PinRecord("App PIN", "sealed")

    @Test fun aPlaceReleasesItsRecordOnce() {
        val place = places.issue(APP, record)
        assertEquals(APP, places.consume(place) { target, saved ->
            assertEquals(record, saved)
            target
        })
        assertNull(places.consume(place) { _, _ -> error("A consumed place released a PIN") })
    }

    @Test fun aPlaceExpiresAtItsDeadline() {
        val place = places.issue(APP, record)
        nowMs += PinLimits.PLACE_TTL_MS
        assertNull(places.consume(place) { _, _ -> error("An expired place released a PIN") })
    }

    @Test fun forgettingOneTargetInvalidatesItsPlaces() {
        val appPlace = places.issue(APP, record)
        val lockPlace = places.issue(PinTarget.LOCK_SCREEN, record)
        places.delete(PinTarget.LOCK_SCREEN)
        assertNull(places.consume(lockPlace) { _, _ -> error("A forgotten place released a PIN") })
        assertEquals(APP, places.consume(appPlace) { target, _ -> target })
    }

    @Test fun appPinsAskByDefaultAndTheLockScreenNeverAsks() {
        val stored = receptor.core.ReceptorJson.decodeFromString(PinRecord.serializer(), """{"label":"App PIN","sealed":"sealed"}""")
        assertTrue(stored.shouldAsk(APP))
        assertFalse(stored.shouldAsk(PinTarget.LOCK_SCREEN))
        assertFalse(PinRecord("App PIN", "sealed", ask = false).shouldAsk(APP))
    }

    @Test fun aRefusalHasOnlyAReason() {
        assertEquals("""{"reason":"not-found"}""", PinRefusal.NOT_FOUND.encode())
        assertTrue(PinRefusal.entries.none { it.encode().contains("\"pin\"") })
    }

    companion object {
        private const val APP = "example.app"
    }
}
