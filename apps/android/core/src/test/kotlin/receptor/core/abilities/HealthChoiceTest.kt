package receptor.core.abilities

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HealthChoiceTest {
    private val steps = "android.permission.health.READ_STEPS"
    private val sleep = "android.permission.health.READ_SLEEP"
    private val weight = "android.permission.health.WRITE_WEIGHT"

    @Test
    fun `cancelling the chooser keeps the saved choice while Health Connect still holds access`() {
        assertEquals(setOf(steps), HealthChoice.toChosenAfterChooser(previous = setOf(steps), result = emptySet(), held = setOf(steps, sleep)))
    }

    @Test
    fun `confirming the chooser with nothing allowed clears the choice because Health Connect holds nothing`() {
        assertEquals(emptySet(), HealthChoice.toChosenAfterChooser(previous = setOf(steps), result = emptySet(), held = emptySet()))
    }

    @Test
    fun `confirming the chooser saves exactly what the owner allowed`() {
        assertEquals(setOf(steps, weight), HealthChoice.toChosenAfterChooser(previous = setOf(sleep), result = setOf(steps, weight), held = setOf(steps, weight)))
    }

    @Test
    fun `the first chooser with nothing allowed leaves no choice`() {
        assertEquals(emptySet(), HealthChoice.toChosenAfterChooser(previous = emptySet(), result = emptySet(), held = emptySet()))
    }

    @Test
    fun `access needs a chosen type that Health Connect still holds`() {
        assertTrue(HealthChoice.hasAccess(chosen = setOf(steps, sleep), held = setOf(steps)))
        assertFalse(HealthChoice.hasAccess(chosen = setOf(steps), held = setOf(sleep)))
        assertFalse(HealthChoice.hasAccess(chosen = setOf(steps), held = emptySet()))
        assertFalse(HealthChoice.hasAccess(chosen = emptySet(), held = setOf(steps)))
    }

    @Test
    fun `extra access is what Health Connect holds beyond the choice`() {
        assertEquals(setOf(sleep, weight), HealthChoice.listExtra(chosen = setOf(steps), held = setOf(steps, sleep, weight)))
        assertEquals(emptySet(), HealthChoice.listExtra(chosen = setOf(steps, sleep), held = setOf(steps)))
    }

    @Test
    fun `usable permissions are the chosen ones Health Connect still holds`() {
        assertEquals(setOf(steps), HealthChoice.listUsable(chosen = setOf(steps, weight), held = setOf(steps, sleep)))
        assertEquals(emptySet(), HealthChoice.listUsable(chosen = emptySet(), held = setOf(steps, sleep, weight)))
    }

    @Test fun `asking for one kind of record keeps the kinds chosen before`() {
        assertEquals(setOf(sleep, steps), HealthChoice.toChosenAfterAskingFor(setOf(sleep), setOf(steps)))
        assertEquals(setOf(sleep), HealthChoice.toChosenAfterAskingFor(setOf(sleep), emptySet()))
    }
}
