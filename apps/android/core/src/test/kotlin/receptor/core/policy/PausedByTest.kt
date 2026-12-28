package receptor.core.policy

import kotlin.test.Test
import kotlin.test.assertEquals

class PausedByTest {
    @Test fun aPhoneThatIsNotPausedHasNoPauseLine() {
        for (from in listOf(null, "Receptor", "the tile")) assertEquals(null, PausedBy.find(isPaused = false, storedFrom = from))
    }

    @Test fun aPauseFromTheAppIsHereAndAnyOtherNamesWhereItCameFrom() {
        assertEquals(PausedBy.OwnerHere, PausedBy.find(isPaused = true, storedFrom = null))
        assertEquals(PausedBy.OwnerHere, PausedBy.find(isPaused = true, storedFrom = "Receptor"))
        assertEquals(PausedBy.OwnerFrom("the tile"), PausedBy.find(isPaused = true, storedFrom = "the tile"))
    }

    @Test fun aRecordedPauseWithoutAPlaceWasMadeHere() {
        assertEquals(PausedBy.OwnerHere, PausedBy.toPausedBy(null))
        assertEquals(PausedBy.OwnerHere, PausedBy.toPausedBy("Receptor"))
        assertEquals(PausedBy.OwnerFrom("your dashboard"), PausedBy.toPausedBy("your dashboard"))
    }

    @Test fun theStoredMarksKeepTheirBytes() {
        assertEquals("Receptor" to "your dashboard", PausedBy.HERE to PausedBy.DASHBOARD)
    }
}
