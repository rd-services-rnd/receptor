package app.receptor.uikit.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ReceptorColorsTest {
    private val wallpaper = Color(0xFF123456)
    private val light = lightColorScheme().withClearTonalControls(isDark = false).toReceptorColors(isDark = false)
    private val dark = darkColorScheme().withClearTonalControls(isDark = true).toReceptorColors(isDark = true)

    @Test fun `surfaces and the accent come from the phone`() {
        val colours = lightColorScheme(primary = wallpaper, surfaceContainer = wallpaper).toReceptorColors(isDark = false)
        assertEquals(wallpaper, colours.accent)
        assertEquals(wallpaper, colours.bg)
    }

    @Test fun `the four state colours stay the same whatever the wallpaper is`() {
        for (isDark in listOf(false, true)) {
            val plain = (if (isDark) darkColorScheme() else lightColorScheme()).toReceptorColors(isDark)
            val tinted = darkColorScheme(primary = wallpaper, error = wallpaper, errorContainer = wallpaper).toReceptorColors(isDark)
            assertEquals(plain.toStates(), tinted.toStates())
        }
    }

    @Test fun `Material parts that show an error use the fixed danger colours`() {
        val scheme = lightColorScheme(error = wallpaper, errorContainer = wallpaper).withFixedErrorColours(isDark = false)
        val colours = scheme.toReceptorColors(isDark = false)
        assertEquals(colours.danger, scheme.error)
        assertEquals(colours.dangerBg, scheme.errorContainer)
    }

    @Test fun `every text and state colour can be read on every surface`() {
        for (colours in listOf(light, dark)) {
            val words = with(colours) { listOf(text, text2, accent, ok, ask, danger) }
            val surfaces = with(colours) { listOf(bg, surface, bar) }
            for (word in words) for (surface in surfaces) assertTrue(toContrast(word, surface) >= 4.5f, "$word on $surface")
        }
    }

    @Test fun `groups, chosen rows and tonal controls stand out from what is behind them`() {
        for (colours in listOf(light, dark)) {
            for (behind in listOf(colours.bg, colours.sheet)) assertTrue(toContrast(colours.surface, behind) >= 1.14f)
            assertTrue(toContrast(colours.chosen, colours.surface) >= 1.2f)
            for (behind in listOf(colours.bg, colours.surface, colours.bar)) assertTrue(toContrast(colours.tonal, behind) >= 1.2f)
        }
    }

    @Test fun `outlines and divided switches can be seen on every surface`() {
        for (colours in listOf(light, dark)) with(colours) {
            for (behind in listOf(bg, surface, bar)) assertTrue(toContrast(edge, behind) >= 3f)
        }
    }

    @Test fun `the tick in a switch can be seen when the wallpaper gives a dark container text colour`() {
        val scheme = darkColorScheme(primary = Color(0xFFB0A2FF), onPrimary = Color(0xFF2D0096), onPrimaryContainer = Color(0xFF220076))
        assertTrue(toContrast(scheme.onPrimaryContainer, scheme.onPrimary) < 3f)
        assertTrue(toContrast(scheme.switchTick, scheme.onPrimary) >= 3f)
        for (plain in listOf(lightColorScheme(), darkColorScheme())) assertTrue(toContrast(plain.switchTick, plain.onPrimary) >= 3f)
    }

    private fun toContrast(one: Color, other: Color): Float {
        val (dark, light) = listOf(one.luminance(), other.luminance()).sorted()
        return (light + 0.05f) / (dark + 0.05f)
    }

    private fun ReceptorColors.toStates() = listOf(ok, ask, askBg, danger, dangerBg)
}
