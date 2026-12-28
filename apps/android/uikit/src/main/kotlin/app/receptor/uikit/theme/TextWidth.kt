package app.receptor.uikit.theme

import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp

@Composable
internal fun measureWidestText(texts: List<String>, style: TextStyle): Dp {
    val measurer = rememberTextMeasurer()
    val widestPx = texts.maxOfOrNull { measurer.measure(it, style, softWrap = false).size.width } ?: 0
    return with(LocalDensity.current) { widestPx.toDp() }
}
