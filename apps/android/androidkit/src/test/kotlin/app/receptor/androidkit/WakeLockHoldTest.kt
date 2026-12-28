package app.receptor.androidkit

import kotlin.test.Test
import kotlin.test.assertEquals

class WakeLockHoldTest {
    private var nowMs = 0L
    private var held = false
    private var releases = 0
    private val acquisitions = mutableListOf<Long>()
    private val hold = WakeLockHold(
        nowMs = { nowMs },
        isHeld = { held },
        acquire = {
            acquisitions += it
            held = true
        },
        release = {
            releases++
            held = false
        },
    )

    @Test fun overlapsExtendOnlyToALaterDeadlineAndReleaseOnce() {
        hold.begin(100)
        nowMs = 80
        hold.begin(50)
        hold.begin(10)
        assertEquals(listOf(100L, 50L), acquisitions)
        hold.end()
        hold.end()
        assertEquals(0, releases)
        hold.end()
        assertEquals(1, releases)
    }

    @Test fun anotherBeginReacquiresAnExpiredLockDuringActiveWork() {
        hold.begin(100)
        nowMs = 101
        held = false
        hold.begin(20)
        assertEquals(listOf(100L, 20L), acquisitions)
        hold.end()
        assertEquals(0, releases)
        hold.end()
        assertEquals(1, releases)
    }

    @Test fun releaseAllClearsEveryHoldAndItsDeadline() {
        hold.begin(100)
        hold.begin(200)
        hold.releaseAll()
        hold.releaseAll()
        hold.end()
        assertEquals(1, releases)
        hold.begin(10)
        hold.end()
        assertEquals(listOf(100L, 200L, 10L), acquisitions)
        assertEquals(2, releases)
    }
}
