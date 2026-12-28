package receptor.core.prefs

import kotlinx.serialization.builtins.ListSerializer
import receptor.core.ReceptorJson
import kotlin.test.Test
import kotlin.test.assertEquals

class NoticeKindTest {
    private val serializer = ListSerializer(NoticeKind.serializer())

    @Test fun storedKindsKeepTheirStoredValues() {
        assertEquals(
            listOf("tried", "missed", "module_updated", "module_off_after_update", "module_off_with_other", "usage_limit"),
            NoticeKind.Known.entries.map { it.stored },
        )
    }

    @Test fun everyStoredKindReadsBackAsTheSameKindAndWritesTheSameText() {
        val stored = "[\"tried\",\"missed\",\"module_updated\",\"module_off_after_update\",\"module_off_with_other\",\"usage_limit\"]"
        val kinds = ReceptorJson.decodeFromString(serializer, stored)
        assertEquals(NoticeKind.Known.entries, kinds)
        assertEquals(stored, ReceptorJson.encodeToString(serializer, kinds))
    }

    @Test fun aKindFromANewerBuildStaysReadableAndIsWrittenBackUnchanged() {
        val kinds = ReceptorJson.decodeFromString(serializer, "[\"future\"]")
        assertEquals(listOf<NoticeKind>(NoticeKind.Unknown("future")), kinds)
        assertEquals("[\"future\"]", ReceptorJson.encodeToString(serializer, kinds))
    }
}
