package app.receptor.uikit.page

import app.receptor.uikit.theme.Glyphs
import kotlin.test.Test
import kotlin.test.assertEquals

class BannerToneTest {
    @Test fun eachToneKeepsItsGlyph() {
        assertEquals(
            mapOf(BannerTone.Info to Glyphs.mark, BannerTone.Ask to Glyphs.question, BannerTone.Danger to Glyphs.barred),
            BannerTone.entries.associateWith { it.glyph },
        )
    }
}
