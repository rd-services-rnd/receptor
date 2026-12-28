package receptor.core.cli

import kotlinx.serialization.Serializable
import receptor.core.prefs.StoredAppRules
import kotlin.test.Test
import kotlin.test.assertEquals

class StoredAppRulesTest {
    @Serializable
    private data class Rule(val allowed: Boolean, val decidedAt: Long, val lastUsed: Long = 0, val kept: Boolean = false)

    @Test fun keepsDefaultsUnknownFieldsDuplicateKeysAndWholeMapFailure() {
        val cases = listOf(
            null to emptyMap(), "{}" to emptyMap(),
            "{\"p\":{\"allowed\":true,\"decidedAt\":123}}" to mapOf("p" to Rule(true, 123)),
            "{\"p\":{\"allowed\":false,\"decidedAt\":-1,\"lastUsed\":9,\"kept\":true,\"future\":0}}" to mapOf("p" to Rule(false, -1, 9, true)),
            "{\"p\":{\"allowed\":true,\"decidedAt\":1},\"p\":{\"allowed\":false,\"decidedAt\":2}}" to mapOf("p" to Rule(false, 2)),
            "" to emptyMap(), "null" to emptyMap(), "[]" to emptyMap(), "{\"p\":{}}" to emptyMap(),
            "{\"p\":{\"allowed\":true,\"decidedAt\":null}}" to emptyMap(),
            "{\"p\":{\"allowed\":true,\"decidedAt\":1},\"q\":{}}" to emptyMap(),
        )
        for ((stored, expected) in cases) {
            val events = mutableListOf<String>()
            assertEquals(expected, StoredAppRules.parse(stored, Rule.serializer(), events::add))
            assertEquals(if (stored != null && expected.isEmpty() && stored != "{}") listOf("Invalid stored app rules") else emptyList(), events)
        }
    }
}
