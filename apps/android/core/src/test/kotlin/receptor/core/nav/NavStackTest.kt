package receptor.core.nav

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NavStackTest {
    private sealed interface TestRoute {
        data object Home : TestRoute
        data object Setup : TestRoute
        data class Detail(val name: String) : TestRoute
        data class Mode(val id: String) : TestRoute
        data class Custom(val id: String) : TestRoute
        data class Walk(val visit: Int) : TestRoute
        data class Access(val visit: Int) : TestRoute
    }

    @Test
    fun `initial stack holds only root with id one and cannot pop`() {
        val stack = NavStack.initial<TestRoute>(TestRoute.Home)
        assertEquals(listOf(TestRoute.Home), stack.routes)
        assertEquals(1L, stack.currentEntry.id)
        assertEquals("1", stack.currentEntry.toSavedStateKey())
        assertEquals(2L, stack.nextEntryId)
        assertFalse(stack.canPop)
        assertNull(stack.pop())
    }

    @Test
    fun `pushing and revisiting the same route allocates distinct entry ids and records removed ids`() {
        val s1 = NavStack.initial<TestRoute>(TestRoute.Home)
            .push(TestRoute.Detail("claude"))
        val firstKey = s1.currentEntry.toSavedStateKey()

        val s2 = s1.push(TestRoute.Detail("claude"))
        assertEquals(s1.entries, s2.entries)

        val popped = s2.pop()!!
        assertTrue(popped.isBack)
        assertEquals(listOf(s1.currentEntry.id), popped.removedEntryIds)

        val (drained, removed) = popped.drainRemovedEntryIds()
        assertEquals(listOf(s1.currentEntry.id), removed)
        assertTrue(drained.removedEntryIds.isEmpty())

        val revisited = drained.push(TestRoute.Detail("claude"))
        val secondKey = revisited.currentEntry.toSavedStateKey()
        assertNotEquals(firstKey, secondKey)
        assertFalse(revisited.isBack)
    }

    @Test
    fun `replace never overwrites root and collapses adjacent duplicate routes`() {
        val atRoot = NavStack.initial<TestRoute>(TestRoute.Home)
        val afterRootReplace = atRoot.replace(TestRoute.Detail("a"))
        assertEquals(listOf(TestRoute.Home, TestRoute.Detail("a")), afterRootReplace.routes)
        assertFalse(afterRootReplace.isBack)

        val sameTop = afterRootReplace.replace(TestRoute.Detail("a"))
        assertEquals(afterRootReplace.entries, sameTop.entries)
        assertTrue(sameTop.removedEntryIds.isEmpty())

        val replaced = afterRootReplace.replace(TestRoute.Detail("b"))
        assertEquals(listOf(TestRoute.Home, TestRoute.Detail("b")), replaced.routes)
        assertEquals(listOf(afterRootReplace.currentEntry.id), replaced.removedEntryIds)
        assertNotEquals(afterRootReplace.currentEntry.id, replaced.currentEntry.id)

        val pushedMode = NavStack.initial<TestRoute>(TestRoute.Home)
            .push(TestRoute.Mode("c1"))
            .push(TestRoute.Custom("c1"))
        val backToMode = pushedMode.replace(TestRoute.Mode("c1"))
        assertEquals(listOf(TestRoute.Home, TestRoute.Mode("c1")), backToMode.routes)
        assertTrue(backToMode.isBack)
        assertEquals(listOf(pushedMode.currentEntry.id), backToMode.removedEntryIds)
    }

    @Test
    fun `reset preserves root entry id and marks every dropped entry for removal`() {
        val stack = NavStack.initial<TestRoute>(TestRoute.Home)
            .push(TestRoute.Setup)
            .push(TestRoute.Detail("step1"))
            .push(TestRoute.Detail("step2"))
        val droppedIds = stack.entries.drop(1).map { it.id }

        val toHome = stack.reset(TestRoute.Home)
        assertEquals(listOf<NavEntry<TestRoute>>(NavEntry(1L, TestRoute.Home)), toHome.entries)
        assertEquals(droppedIds, toHome.removedEntryIds)
        assertFalse(toHome.isBack)

        val toSetup = stack.reset(TestRoute.Setup)
        assertEquals(listOf(TestRoute.Home, TestRoute.Setup), toSetup.routes)
        assertEquals(1L, toSetup.entries.first().id)
        assertEquals(droppedIds, toSetup.removedEntryIds)
    }

    @Test
    fun `popToLastOrPush returns to an earlier matching entry or pushes fallback`() {
        val withEarlier = NavStack.initial<TestRoute>(TestRoute.Home)
            .push(TestRoute.Detail("addr"))
            .push(TestRoute.Detail("choose"))
            .push(TestRoute.Detail("client"))
        val poppedToAddr = withEarlier.popToLastOrPush({ it == TestRoute.Detail("addr") }, TestRoute.Detail("manage"))
        assertEquals(listOf(TestRoute.Home, TestRoute.Detail("addr")), poppedToAddr.routes)
        assertTrue(poppedToAddr.isBack)
        assertEquals(2, poppedToAddr.removedEntryIds.size)

        val alreadyAtTop = poppedToAddr.popToLastOrPush({ it == TestRoute.Detail("addr") }, TestRoute.Detail("manage"))
        assertEquals(poppedToAddr, alreadyAtTop)

        val pushedNew = NavStack.initial<TestRoute>(TestRoute.Home)
            .push(TestRoute.Detail("client"))
            .popToLastOrPush({ it == TestRoute.Detail("addr") }, TestRoute.Detail("manage"))
        assertEquals(listOf(TestRoute.Home, TestRoute.Detail("client"), TestRoute.Detail("manage")), pushedNew.routes)
        assertFalse(pushedNew.isBack)
    }

    @Test
    fun `popWhile removes consecutive matching tail entries without touching root`() {
        val stack = NavStack.initial<TestRoute>(TestRoute.Home)
            .push(TestRoute.Detail("keep"))
            .push(TestRoute.Detail("drop1"))
            .push(TestRoute.Detail("drop2"))
        val popped = stack.popWhile { it is TestRoute.Detail && it.name.startsWith("drop") }
        assertEquals(listOf(TestRoute.Home, TestRoute.Detail("keep")), popped.routes)
        assertTrue(popped.isBack)
        assertEquals(2, popped.removedEntryIds.size)
    }

    @Test
    fun `visit counters increment across separate visits and skip duplicate top`() {
        val firstWalk = NavStack.initial<TestRoute>(TestRoute.Home)
            .pushGrantWalk({ it is TestRoute.Walk }) { TestRoute.Walk(it) }
            .pushGrantWalk({ it is TestRoute.Walk }) { TestRoute.Walk(it) }
        assertEquals(listOf(TestRoute.Home, TestRoute.Walk(1)), firstWalk.routes)
        assertEquals(1, firstWalk.grantWalkVisits)

        val secondWalk = firstWalk.pop()!!
            .pushGrantWalk({ it is TestRoute.Walk }) { TestRoute.Walk(it) }
        assertEquals(listOf(TestRoute.Home, TestRoute.Walk(2)), secondWalk.routes)
        assertEquals(2, secondWalk.grantWalkVisits)

        val firstAccess = secondWalk
            .pushAndroidAccess({ it is TestRoute.Access }) { TestRoute.Access(it) }
            .pushAndroidAccess({ it is TestRoute.Access }) { TestRoute.Access(it) }
        assertEquals(TestRoute.Access(1), firstAccess.current)
        assertEquals(1, firstAccess.androidAccessVisits)
    }

    @Test
    fun `system back is blocked on incomplete setup but allowed once setup is done or covered`() {
        val root = NavStack.initial<TestRoute>(TestRoute.Home)
        assertFalse(root.canSystemBack(isSetupDone = false) { it == TestRoute.Setup })
        assertFalse(root.canSystemBack(isSetupDone = true) { it == TestRoute.Setup })

        val atSetup = root.reset(TestRoute.Setup)
        assertFalse(atSetup.canSystemBack(isSetupDone = false) { it == TestRoute.Setup })
        assertTrue(atSetup.canSystemBack(isSetupDone = true) { it == TestRoute.Setup })

        val aboveSetup = atSetup.push(TestRoute.Detail("updates"))
        assertTrue(aboveSetup.canSystemBack(isSetupDone = false) { it == TestRoute.Setup })
    }
}
