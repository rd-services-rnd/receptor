package receptor.core.abilities

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class GrantWalkTest {
    private val runtime = GrantStep(GrantKind.RUNTIME_PERMISSIONS, listOf("READ_CONTACTS"))
    private val health = GrantStep(GrantKind.HEALTH_CONNECT)
    private val notifications = GrantStep(GrantKind.NOTIFICATION_ACCESS)

    private fun atStep(walk: GrantWalk): GrantWalk.AtStep = assertIs<GrantWalk.AtStep>(walk)

    @Test
    fun `the walk starts on the first step`() {
        val walk = atStep(GrantWalk.build(listOf(runtime, health, notifications), emptySet(), emptySet(), isChecking = false))
        assertEquals(runtime, walk.step)
        assertEquals(1, walk.position)
        assertEquals(3, walk.total)
    }

    @Test
    fun `a step that is done moves the walk on and counts as handled`() {
        val first = GrantWalk.build(listOf(runtime, health, notifications), emptySet(), emptySet(), isChecking = false)
        val walk = atStep(GrantWalk.build(listOf(health, notifications), first.seen, emptySet(), isChecking = false))
        assertEquals(health, walk.step)
        assertEquals(2, walk.position)
        assertEquals(3, walk.total)
    }

    @Test
    fun `a skipped step is passed over and counts as handled`() {
        val first = GrantWalk.build(listOf(runtime, health, notifications), emptySet(), emptySet(), isChecking = false)
        val walk = atStep(GrantWalk.build(listOf(runtime, health, notifications), first.seen, setOf(GrantKind.RUNTIME_PERMISSIONS), isChecking = false))
        assertEquals(health, walk.step)
        assertEquals(2, walk.position)
        assertEquals(3, walk.total)
    }

    @Test
    fun `a step that appears later grows the total`() {
        val background = GrantStep(GrantKind.BACKGROUND_LOCATION)
        val first = GrantWalk.build(listOf(runtime, health), emptySet(), emptySet(), isChecking = false)
        val walk = atStep(GrantWalk.build(listOf(background, health), first.seen, emptySet(), isChecking = false))
        assertEquals(background, walk.step)
        assertEquals(2, walk.position)
        assertEquals(3, walk.total)
    }

    @Test
    fun `the walk is done when nothing is left`() {
        val first = GrantWalk.build(listOf(runtime), emptySet(), emptySet(), isChecking = false)
        assertIs<GrantWalk.Done>(GrantWalk.build(emptyList(), first.seen, emptySet(), isChecking = false))
    }

    @Test
    fun `the walk is done when only skipped steps are left`() {
        val first = GrantWalk.build(listOf(runtime, health), emptySet(), emptySet(), isChecking = false)
        assertIs<GrantWalk.Done>(GrantWalk.build(listOf(health), first.seen, setOf(GrantKind.HEALTH_CONNECT), isChecking = false))
    }

    @Test
    fun `a finished walk still remembers every step it showed`() {
        val first = GrantWalk.build(listOf(runtime, health), emptySet(), emptySet(), isChecking = false)
        val done = GrantWalk.build(emptyList(), first.seen, emptySet(), isChecking = false)
        assertEquals(setOf(GrantKind.RUNTIME_PERMISSIONS, GrantKind.HEALTH_CONNECT), done.seen)
    }

    @Test
    fun `a walk that begins with nothing to do is done at once`() {
        assertIs<GrantWalk.Done>(GrantWalk.build(emptyList(), emptySet(), emptySet(), isChecking = false))
    }

    @Test
    fun `the walk is all set when every chosen ability is on or has nothing to ask`() {
        assertTrue(GrantWalk.isAllSet(listOf(AbilityStatus.ON, AbilityStatus.ON)))
        assertTrue(GrantWalk.isAllSet(listOf(AbilityStatus.ON, AbilityStatus.NOT_ON_THIS_PHONE)))
        assertTrue(GrantWalk.isAllSet(emptyList()))
    }

    @Test
    fun `the walk is not all set while any chosen ability needs access, is checking or is partly on`() {
        listOf(AbilityStatus.NEEDS_ACCESS, AbilityStatus.CHECKING_ACCESS, AbilityStatus.PARTLY_ON).forEach { left ->
            assertFalse(GrantWalk.isAllSet(listOf(AbilityStatus.ON, left)), left.name)
            assertFalse(GrantWalk.isAllSet(listOf(left)), left.name)
        }
    }
    @Test
    fun `the walk is checking, not done, when nothing is left to ask but a grant is unknown`() {
        val first = GrantWalk.build(listOf(runtime), emptySet(), emptySet(), isChecking = true)
        val walk = GrantWalk.build(emptyList(), first.seen, emptySet(), isChecking = true)
        assertIs<GrantWalk.Checking>(walk)
        assertEquals(setOf(GrantKind.RUNTIME_PERMISSIONS), walk.seen)
    }

    @Test
    fun `a step still wins over checking`() {
        val walk = atStep(GrantWalk.build(listOf(runtime), emptySet(), emptySet(), isChecking = true))
        assertEquals(runtime, walk.step)
    }

    @Test
    fun `the walk is checking when only skipped steps are left and a grant is unknown`() {
        val first = GrantWalk.build(listOf(health), emptySet(), emptySet(), isChecking = true)
        assertIs<GrantWalk.Checking>(GrantWalk.build(listOf(health), first.seen, setOf(GrantKind.HEALTH_CONNECT), isChecking = true))
    }
}
