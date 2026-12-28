package receptor.core.prefs

import kotlin.test.Test
import kotlin.test.assertEquals

class OwnerNameSnapshotTest {
    @Test fun `a missing name is the owner, and only the owner's own settings also replace a blank one`() {
        val names = listOf("the owner", " label ", "日本語", "\u0000", "label-1")
        for (source in OwnerName.Source.entries) {
            assertEquals("the owner", source.parse(null), "$source")
            for (name in names) assertEquals(name, source.parse(name), "$source")
        }
        for (blank in listOf("", " ", "\t\n", "\u00a0")) {
            assertEquals("the owner", OwnerName.Source.OWNER_SETTINGS.parse(blank))
            assertEquals(blank, OwnerName.Source.SHELL_SETTINGS.parse(blank))
        }
        assertEquals("the owner", OwnerName.Source.COPIED_CONFIG.parse(""))
        for (blank in listOf(" ", "\t\n", "\u00a0")) assertEquals(blank, OwnerName.Source.COPIED_CONFIG.parse(blank))
        assertEquals("the owner", OwnerName.DEFAULT)
    }
}
