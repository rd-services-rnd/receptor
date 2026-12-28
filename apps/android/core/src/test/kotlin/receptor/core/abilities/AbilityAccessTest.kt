package receptor.core.abilities

import kotlin.test.Test
import kotlin.test.assertEquals

class AbilityAccessTest {
    @Test
    fun `access is limited when only some of it is held`() {
        assertEquals(AbilityAccess.GRANTED, AbilityAccess.build(listOf(PartGrant.GRANTED, PartGrant.GRANTED)))
        assertEquals(AbilityAccess.LIMITED, AbilityAccess.build(listOf(PartGrant.GRANTED, PartGrant.MISSING)))
        assertEquals(AbilityAccess.LIMITED, AbilityAccess.build(listOf(PartGrant.UNKNOWN, PartGrant.GRANTED)))
        assertEquals(AbilityAccess.UNKNOWN, AbilityAccess.build(listOf(PartGrant.UNKNOWN, PartGrant.MISSING)))
        assertEquals(AbilityAccess.DENIED, AbilityAccess.build(listOf(PartGrant.MISSING)))
    }
}
