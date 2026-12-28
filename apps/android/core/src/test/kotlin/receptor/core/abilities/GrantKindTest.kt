package receptor.core.abilities

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class GrantKindTest {
    @Test
    fun `every kind is found by its own name`() {
        assertEquals(GrantKind.entries, GrantKind.entries.map { GrantKind.find(it.name) })
    }

    @Test
    fun `a name that is not a kind finds nothing`() {
        assertNull(GrantKind.find("NO_SUCH_KIND"))
        assertNull(GrantKind.find("runtime_permissions"))
        assertNull(GrantKind.find(""))
        assertNull(GrantKind.find(null))
    }
}
