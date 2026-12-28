package receptor.core.nav

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NavSnapshotTest {
    private fun encodeRoute(route: String): String = route
    private fun decodeRoute(raw: String): String? = raw.takeIf { it.startsWith("route:") }

    @Test
    fun `round trip preserves stack entries ids visit counters and pending removals`() {
        val stack = NavStack.initial("route:home")
            .push("route:connections")
            .pushGrantWalk({ it.startsWith("route:walk:") }) { "route:walk:$it" }
            .pushAndroidAccess({ it.startsWith("route:access:") }) { "route:access:$it" }
            .pop()!!
            .push("route:settings")

        val json = NavSnapshot.fromNavStack(stack, ::encodeRoute).toJson()
        val failures = mutableListOf<String>()
        val parsed = NavSnapshot.parse(json) { failures += it }
        assertNotNull(parsed)
        assertTrue(failures.isEmpty())

        val restored = parsed.toNavStack("route:home", ::decodeRoute)
        assertNotNull(restored)
        assertEquals(stack.entries, restored.entries)
        assertEquals(stack.nextEntryId, restored.nextEntryId)
        assertEquals(stack.grantWalkVisits, restored.grantWalkVisits)
        assertEquals(stack.androidAccessVisits, restored.androidAccessVisits)
        assertEquals(stack.removedEntryIds, restored.removedEntryIds)
    }

    @Test
    fun `blank or malformed snapshot returns null and malformed logs failure`() {
        val blankFailures = mutableListOf<String>()
        assertNull(NavSnapshot.parse(null) { blankFailures += it })
        assertNull(NavSnapshot.parse("   ") { blankFailures += it })
        assertTrue(blankFailures.isEmpty())

        val badFailures = mutableListOf<String>()
        assertNull(NavSnapshot.parse("{bad json", badFailures::add))
        assertEquals(listOf("Invalid saved navigation snapshot"), badFailures)
    }

    @Test
    fun `invalid snapshot invariants are rejected without throwing`() {
        val valid = listOf(NavEntryRecord(1L, "route:home"), NavEntryRecord(2L, "route:settings"))
        val badSnapshots = listOf(
            NavSnapshot(emptyList(), nextEntryId = 2L),
            NavSnapshot(listOf(NavEntryRecord(0L, "route:home")), nextEntryId = 2L),
            NavSnapshot(listOf(NavEntryRecord(1L, "route:home"), NavEntryRecord(1L, "route:settings")), nextEntryId = 3L),
            NavSnapshot(valid, nextEntryId = 2L),
            NavSnapshot(valid, nextEntryId = 3L, grantWalkVisits = -1),
            NavSnapshot(valid, nextEntryId = 3L, androidAccessVisits = -1),
            NavSnapshot(valid, nextEntryId = 3L, removedEntryIds = listOf(0L)),
            NavSnapshot(valid, nextEntryId = 3L, removedEntryIds = listOf(2L)),
            NavSnapshot(listOf(NavEntryRecord(1L, "route:settings")), nextEntryId = 2L),
            NavSnapshot(listOf(NavEntryRecord(1L, "route:home"), NavEntryRecord(2L, "unknown")), nextEntryId = 3L),
        )
        badSnapshots.forEach { snapshot ->
            assertNull(snapshot.toNavStack("route:home", ::decodeRoute), snapshot.toString())
        }
        assertNull(
            NavSnapshot(valid, nextEntryId = 3L).toNavStack("route:home", ::decodeRoute) { false },
        )
    }
}
