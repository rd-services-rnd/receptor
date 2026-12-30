package receptor.core.agents

import receptor.core.agents.AdditionProgress.Problem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AdditionProgressTest {
    @Test fun `only an app that can't use more phones has no room`() {
        assertEquals(listOf(Problem.FULL), Problem.entries.filterNot { AdditionProgress.Failed(it).hasRoom })
        assertTrue(AdditionProgress.Idle.hasRoom)
        assertTrue(AdditionProgress.Working.hasRoom)
    }
}
