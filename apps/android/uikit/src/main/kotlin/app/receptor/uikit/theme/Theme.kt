package app.receptor.uikit.theme

import android.content.res.Resources
import android.provider.Settings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.DeviceFontFamilyName
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import receptor.core.FailureRecorder
import receptor.core.catchAndRecordFailure

@Immutable
data class ReceptorType(
    val state: TextStyle,
    val pageTitle: TextStyle,
    val title: TextStyle,
    val section: TextStyle,
    val body: TextStyle,
    val bodyMedium: TextStyle,
    val small: TextStyle,
    val smallMedium: TextStyle,
    val mono: TextStyle,
)

fun TextStyle.tabular(): TextStyle = copy(fontFeatureSettings = "tnum")

object Dimens {
    val unit = 4.dp
    val margin = 16.dp
    val inset = 16.dp
    val section = 24.dp
    val labelGap = 8.dp
    val stackGap = 8.dp
    val itemGap = 12.dp
    val touch = 48.dp
    val row = 56.dp
    val rowTwoLine = 72.dp
    val rowInset = 12.dp
    val rowGap = 2.dp
    val topBar = 64.dp
    val pageColumn = 640.dp
    val pinnedButtonsMinHeight = 480.dp
    val sideRailMinWidth = 600.dp
    val pillInset = 16.dp
    val chip = 32.dp
    val icon = 24.dp
    val fieldLabel = 104.dp
    val photoMinWidth = 104.dp
    val itemPicture = 300.dp
    val pageMark = 8.dp
    val pageMarkCurrent = 24.dp
    val drawingHero = 240.dp
    val drawingTall = 168.dp
    val drawing = 144.dp
    val drawingShort = 88.dp
    val drawingSmall = 48.dp
    val drawingTallMinHeight = 900.dp
    val drawingMinHeight = 700.dp
    val rowDrawing = DpSize(64.dp, 48.dp)
    val rowDrawingMinWidth = 360.dp
    val drawnRow = 96.dp
    val divider = 1.dp
    val switchDivider = 32.dp
}

object ReceptorShapes {
    val group = RoundedCornerShape(20.dp)
    val groupInner = RoundedCornerShape(4.dp)
    val code = RoundedCornerShape(12.dp)
    val full = CircleShape
    val sheet = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
}

const val ANSWER_ARMING_GUARD_MS = 800L

private val LocalReceptorColors = staticCompositionLocalOf<ReceptorColors> { error("No ReceptorTheme") }
private val LocalReceptorType = staticCompositionLocalOf<ReceptorType> { error("No ReceptorTheme") }
private val LocalSceneColours = staticCompositionLocalOf<SceneColours> { error("No ReceptorTheme") }
internal val LocalReduceMotion = staticCompositionLocalOf { false }

object ReceptorTheme {
    val colors: ReceptorColors
        @Composable @ReadOnlyComposable get() = LocalReceptorColors.current
    val type: ReceptorType
        @Composable @ReadOnlyComposable get() = LocalReceptorType.current
    val scenes: SceneColours
        @Composable @ReadOnlyComposable get() = LocalSceneColours.current
    val reduceMotion: Boolean
        @Composable @ReadOnlyComposable get() = LocalReduceMotion.current
}

private fun systemFontName(config: String, recordFailure: FailureRecorder): String {
    val res = Resources.getSystem()
    val id = res.getIdentifier(config, "string", "android")
    val name = if (id == 0) null else recordFailure.catchAndRecordFailure("System font name lookup failed") { res.getString(id) }.getOrNull()
    return name?.takeIf { it.isNotBlank() } ?: "sans-serif"
}

private fun deviceFamily(name: String) = FontFamily(
    Font(DeviceFontFamilyName(name), FontWeight.Normal),
    Font(DeviceFontFamilyName(name), FontWeight.Medium),
)

private fun buildType(recordFailure: FailureRecorder): ReceptorType {
    val headline = deviceFamily(systemFontName("config_headlineFontFamily", recordFailure))
    val body = deviceFamily(systemFontName("config_bodyFontFamily", recordFailure))
    val lines = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)
    fun style(family: FontFamily, size: Int, line: Int, weight: FontWeight) = TextStyle(
        fontFamily = family, fontSize = size.sp, lineHeight = line.sp, fontWeight = weight, lineHeightStyle = lines,
    )
    return ReceptorType(
        state = style(headline, 34, 40, FontWeight.Medium).copy(letterSpacing = (-0.2).sp),
        pageTitle = style(headline, 30, 36, FontWeight.Medium),
        title = style(headline, 22, 28, FontWeight.Normal),
        section = style(headline, 16, 22, FontWeight.Medium),
        body = style(body, 16, 24, FontWeight.Normal),
        bodyMedium = style(body, 16, 24, FontWeight.Medium),
        small = style(body, 14, 20, FontWeight.Normal),
        smallMedium = style(body, 14, 20, FontWeight.Medium),
        mono = style(FontFamily.Monospace, 13, 20, FontWeight.Normal),
    )
}

private fun materialType(t: ReceptorType) = Typography(
    displayLarge = t.state, displayMedium = t.state, displaySmall = t.state,
    headlineLarge = t.state, headlineMedium = t.pageTitle, headlineSmall = t.title,
    titleLarge = t.title, titleMedium = t.bodyMedium, titleSmall = t.smallMedium,
    bodyLarge = t.body, bodyMedium = t.small, bodySmall = t.small,
    labelLarge = t.smallMedium, labelMedium = t.smallMedium, labelSmall = t.smallMedium,
)

@Composable
fun rememberReduceMotion(): Boolean {
    val context = LocalContext.current
    val config = LocalConfiguration.current
    return remember(context, config) {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
}

@Composable
fun ReceptorTheme(
    recordFailure: FailureRecorder,
    dark: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val scheme = dynamicScheme(dark)
    val colors = remember(scheme, dark) { scheme.toReceptorColors(dark) }
    val type = remember { buildType(recordFailure) }
    val reduce = rememberReduceMotion()
    CompositionLocalProvider(
        LocalReceptorColors provides colors,
        LocalReceptorType provides type,
        LocalSceneColours provides toSceneColours(dark),
        LocalReduceMotion provides reduce,
    ) {
        MaterialTheme(
            colorScheme = scheme,
            motionScheme = MotionScheme.expressive(),
            typography = remember(type) { materialType(type) },
        ) {
            CompositionLocalProvider(
                LocalContentColor provides colors.text,
                LocalTextStyle provides type.body,
                content = content,
            )
        }
    }
}
