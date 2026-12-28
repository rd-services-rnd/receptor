package app.receptor.module.places

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlacesRegistrationTest {
    @Test fun replacementRejectsOldBroadcastsEvenWhenTheFenceIdIsReused() {
        val current = PlacesRegistration("current", 100)
        val registered = setOf(4)
        assertFalse(current.accepts("previous", 4, registered))
        assertFalse(current.accepts(null, 4, registered))
        assertFalse(current.accepts("current", 5, registered))
        assertTrue(current.accepts("current", 4, registered))
    }

    @Test fun fixesFromBeforeTheRegistrationAreDropped() {
        val current = PlacesRegistration("current", 100)
        assertFalse(current.acceptsFix(99))
        assertTrue(current.acceptsFix(100))
    }
}
