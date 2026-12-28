package receptor.core.cli

import kotlin.test.Test
import kotlin.test.assertEquals

class UnavailableCauseTest {
    @Test fun `each cause is found from the message it gives the agent`() {
        UnavailableCause.entries.forEach { assertEquals(it, UnavailableCause.find(it.message)) }
    }

    @Test fun `any other message or none has no known cause`() {
        assertEquals(null, UnavailableCause.find("A batch can ask about at most 20 steps; this one has 21."))
        assertEquals(null, UnavailableCause.find(null))
    }
}
