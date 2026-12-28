package app.receptor.uikit.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext

@Immutable
data class ReceptorColors(
    val bg: Color,
    val surface: Color,
    val bar: Color,
    val sheet: Color,
    val divider: Color,
    val edge: Color,
    val tonal: Color,
    val onTonal: Color,
    val chosen: Color,
    val onChosen: Color,
    val text: Color,
    val text2: Color,
    val accent: Color,
    val ok: Color,
    val ask: Color,
    val askBg: Color,
    val danger: Color,
    val dangerBg: Color,
)

private class StateColours(val ok: Color, val ask: Color, val askBg: Color, val danger: Color, val onDanger: Color, val dangerBg: Color)

private val LightStates = StateColours(
    ok = Color(0xFF187042),
    ask = Color(0xFF8A5100),
    askBg = Color(0xFFFFEFD6),
    danger = Color(0xFFB3261E),
    onDanger = Color(0xFFFFFFFF),
    dangerBg = Color(0xFFFCE4E1),
)

private val DarkStates = StateColours(
    ok = Color(0xFF7BD9A4),
    ask = Color(0xFFFFC06B),
    askBg = Color(0xFF4A3200),
    danger = Color(0xFFFFB4AB),
    onDanger = Color(0xFF690005),
    dangerBg = Color(0xFF5C1A14),
)

private fun getStates(isDark: Boolean): StateColours = if (isDark) DarkStates else LightStates

@Composable
internal fun dynamicScheme(isDark: Boolean): ColorScheme {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    return remember(context, configuration, isDark) {
        (if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)).withFixedErrorColours(isDark).withClearTonalControls(isDark)
    }
}

internal fun ColorScheme.withFixedErrorColours(isDark: Boolean): ColorScheme {
    val states = getStates(isDark)
    return copy(error = states.danger, onError = states.onDanger, errorContainer = states.dangerBg, onErrorContainer = onSurface)
}

internal fun ColorScheme.withClearTonalControls(isDark: Boolean): ColorScheme =
    if (isDark) this else copy(secondaryContainer = secondaryFixedDim, onSecondaryContainer = onSecondaryFixed)

internal val ColorScheme.switchTick: Color get() = primary

internal fun ColorScheme.toReceptorColors(isDark: Boolean): ReceptorColors {
    val states = getStates(isDark)
    return ReceptorColors(
        bg = surfaceContainer,
        surface = if (isDark) surfaceBright else surfaceContainerLowest,
        bar = if (isDark) surfaceContainerHigh else surfaceContainerHighest,
        sheet = if (isDark) surfaceContainerHigh else surfaceContainer,
        divider = outlineVariant,
        edge = outline,
        tonal = secondaryContainer,
        onTonal = onSecondaryContainer,
        chosen = if (isDark) secondaryContainer else secondaryFixed,
        onChosen = if (isDark) onSecondaryContainer else onSecondaryFixed,
        text = onSurface,
        text2 = onSurfaceVariant,
        accent = primary,
        ok = states.ok,
        ask = states.ask,
        askBg = states.askBg,
        danger = states.danger,
        dangerBg = states.dangerBg,
    )
}
