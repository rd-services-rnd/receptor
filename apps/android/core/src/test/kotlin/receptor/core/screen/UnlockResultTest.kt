package receptor.core.screen

import kotlin.test.Test
import kotlin.test.assertEquals

class UnlockResultTest {
    @Test fun `the result agents read stays unlocked or already`() {
        assertEquals(
            listOf("unlocked", "unlocked", "already"),
            listOf(UnlockResult.TYPED_PIN, UnlockResult.OWNER_UNLOCKED, UnlockResult.ALREADY_UNLOCKED).map { it.key },
        )
    }

    @Test fun `a result is found by its name and nothing else`() {
        UnlockResult.entries.forEach { assertEquals(it, UnlockResult.find(it.name)) }
        assertEquals(null, UnlockResult.find("unlocked"))
        assertEquals(null, UnlockResult.find(null))
    }
}
