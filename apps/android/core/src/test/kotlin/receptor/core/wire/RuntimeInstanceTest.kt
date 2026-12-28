package receptor.core.wire

import receptor.core.Ids
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class RuntimeInstanceTest {
    @Test fun aNewInstanceParsesBack() {
        val instance = RuntimeInstance.create(Ids({ it.fill(3) }, { 7 }))
        assertTrue(instance.id.matches(Regex("[a-z0-9]{12}")))
        assertEquals(instance, RuntimeInstance.parse(instance.id))
    }

    @Test fun anythingElseIsRefused() {
        for (raw in listOf(null, "", "UPPER", "with space", "a".repeat(33), "dots.and/slashes")) {
            assertFailsWith<IllegalArgumentException> { RuntimeInstance.parse(raw) }
        }
    }
}
