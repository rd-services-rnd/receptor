package app.receptor.uikit.page

import kotlin.test.Test
import kotlin.test.assertEquals

class StatusLineTest {
    @Test fun `only a state that needs the owner carries a status dot`() {
        assertEquals(listOf(Tone.Ask, Tone.Danger), Tone.entries.filter { it.needsAttention })
    }
}
