package receptor.core.files

import kotlin.test.Test
import kotlin.test.assertEquals

class LinkKindTest {
    @Test fun storedLinkKindsKeepTheirStoredValues() {
        assertEquals(listOf("share", "upload"), LinkKind.Known.entries.map { it.stored })
    }

    @Test fun everyStoredKindReadsBackAsTheSameKind() {
        LinkKind.Known.entries.forEach { assertEquals(it, LinkKind.parse(it.stored)) }
    }

    @Test fun aKindFromANewerBuildStaysReadableWithItsStoredValue() {
        assertEquals(LinkKind.Unknown("future"), LinkKind.parse("future"))
        assertEquals("future", LinkKind.parse("future").stored)
    }
}
