package receptor.core.socket

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SocketPlacesTest {
    @Test fun oneAppCannotTakeThePlacesOfAnother() {
        val places = SocketPlaces(maxPerUid = 2)
        assertTrue(places.tryTake(1))
        assertTrue(places.tryTake(1))
        assertFalse(places.tryTake(1))
        assertTrue(places.tryTake(2))
    }

    @Test fun aPlaceGivenBackCanBeTakenAgain() {
        val places = SocketPlaces(maxPerUid = 1)
        assertTrue(places.tryTake(1))
        assertFalse(places.tryTake(1))
        places.giveBack(1)
        assertTrue(places.tryTake(1))
        assertFalse(places.tryTake(1))
    }
}
