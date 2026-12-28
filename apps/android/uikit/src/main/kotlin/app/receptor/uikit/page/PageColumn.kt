package app.receptor.uikit.page

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.onConsumedWindowInsetsChanged
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import app.receptor.uikit.theme.Dimens

@Composable
fun Modifier.pageColumn(): Modifier = fillMaxWidth()
    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
    .wrapContentWidth()
    .widthIn(max = Dimens.pageColumn)
    .fillMaxWidth()

@Composable
fun PageListArea(modifier: Modifier = Modifier, content: @Composable (PaddingValues) -> Unit) {
    var kept by remember { mutableStateOf(WindowInsets()) }
    BoxWithConstraints(modifier.fillMaxSize().onConsumedWindowInsetsChanged { kept = it }) {
        val direction = LocalLayoutDirection.current
        val safe = WindowInsets.safeDrawing.exclude(kept).asPaddingValues()
        val start = safe.calculateStartPadding(direction)
        val end = safe.calculateEndPadding(direction)
        val side = toColumnSide(maxWidth - start - end) + Dimens.margin
        val bottom = WindowInsets.navigationBars.exclude(kept).asPaddingValues().calculateBottomPadding()
        content(PaddingValues(start = start + side, end = end + side, bottom = bottom + Dimens.section))
    }
}

internal fun toColumnSide(safeWidth: Dp): Dp = ((safeWidth - Dimens.pageColumn) / 2).coerceAtLeast(0.dp)

@Composable
fun hasRoomForPinnedButtons(): Boolean {
    val density = LocalDensity.current
    val height = with(density) { LocalWindowInfo.current.containerSize.height.toDp() }
    return hasRoomForPinnedButtons(height, density.fontScale)
}

internal fun hasRoomForPinnedButtons(windowHeight: Dp, fontScale: Float): Boolean = windowHeight / fontScale >= Dimens.pinnedButtonsMinHeight
