package app.receptor.uikit.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

@Immutable
data class SceneColours(
    val sky: Color,
    val day: Color,
    val leaf: Color,
    val moss: Color,
    val pine: Color,
    val sand: Color,
    val clay: Color,
    val bark: Color,
    val slate: Color,
    val mist: Color,
    val paper: Color,
    val ink: Color,
)

private val LightScene = SceneColours(
    sky = Color(0xFFCFE2EE),
    day = Color(0xFFCFE2EE),
    leaf = Color(0xFFCBDCC6),
    moss = Color(0xFF9DB897),
    pine = Color(0xFF64866A),
    sand = Color(0xFFF0DFC4),
    clay = Color(0xFFCF8F69),
    bark = Color(0xFF7D5138),
    slate = Color(0xFF6C7482),
    mist = Color(0xFFDFE4E8),
    paper = Color(0xFFFFFFFF),
    ink = Color(0xFF2A2A2E),
)

private val DarkScene = SceneColours(
    sky = Color(0xFF2A3C49),
    day = Color(0xFFA9C4D4),
    leaf = Color(0xFF37493B),
    moss = Color(0xFF5F7D63),
    pine = Color(0xFF8CB092),
    sand = Color(0xFF76664D),
    clay = Color(0xFFC68A66),
    bark = Color(0xFF7A4F38),
    slate = Color(0xFFB9C1CE),
    mist = Color(0xFFBFC4C9),
    paper = Color(0xFFE8E6E1),
    ink = Color(0xFF1D1D20),
)

internal fun toSceneColours(isDark: Boolean): SceneColours = if (isDark) DarkScene else LightScene
