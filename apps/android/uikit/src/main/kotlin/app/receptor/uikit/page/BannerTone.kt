package app.receptor.uikit.page

import app.receptor.uikit.theme.Glyphs
import app.receptor.uikit.theme.ReceptorTheme
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

enum class BannerTone(@DrawableRes val glyph: Int) {
    Info(Glyphs.mark),
    Ask(Glyphs.question),
    Danger(Glyphs.barred),
}

@Immutable
data class BannerColours(val fill: Color, val edge: Color)

@Composable
fun BannerTone.toColours(): BannerColours {
    val c = ReceptorTheme.colors
    return when (this) {
        BannerTone.Info -> BannerColours(fill = c.surface, edge = c.edge)
        BannerTone.Ask -> BannerColours(fill = c.askBg, edge = c.ask)
        BannerTone.Danger -> BannerColours(fill = c.dangerBg, edge = c.danger)
    }
}
