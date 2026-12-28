package app.receptor.module.places.access

import kotlin.test.Test
import kotlin.test.assertEquals

class LocationAccessTest {
    private val all = LocationAccess(hasAny = true, hasPrecise = true, hasAllTheTime = true, isPhoneLocationOn = true)

    @Test fun `Android's permissions are asked for in the order Android allows`() {
        assertEquals(LocationNeed.LOCATION, LocationAccess(false, false, false, false).toNeed())
        assertEquals(LocationNeed.PRECISE, all.copy(hasPrecise = false, hasAllTheTime = false).toNeed())
        assertEquals(LocationNeed.ALL_THE_TIME, all.copy(hasAllTheTime = false).toNeed())
        assertEquals(LocationNeed.NOTHING, all.toNeed())
    }

    @Test fun `approximate location all the time still needs the precise one`() {
        assertEquals(LocationNeed.PRECISE, all.copy(hasPrecise = false).toNeed())
    }

    @Test fun `the phone's own switch is mentioned once Android allows everything`() {
        assertEquals(LocationNeed.PHONE_LOCATION, all.copy(isPhoneLocationOn = false).toNeed())
        assertEquals(LocationNeed.ALL_THE_TIME, all.copy(hasAllTheTime = false, isPhoneLocationOn = false).toNeed())
    }
}
