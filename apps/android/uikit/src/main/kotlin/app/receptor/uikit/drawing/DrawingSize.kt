package app.receptor.uikit.drawing

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import app.receptor.uikit.page.isRowStacked
import app.receptor.uikit.theme.Dimens

@Composable
fun getDrawingHeight(tallest: Dp = Dimens.drawingTall): Dp {
    val density = LocalDensity.current
    val height = with(density) { LocalWindowInfo.current.containerSize.height.toDp() }
    return toDrawingHeight(height, density.fontScale, tallest)
}

internal fun toDrawingHeight(windowHeight: Dp, fontScale: Float, tallest: Dp = Dimens.drawingTall): Dp {
    val room = windowHeight / fontScale
    return when {
        room >= Dimens.drawingTallMinHeight -> tallest
        room >= Dimens.drawingMinHeight -> Dimens.drawing
        room >= Dimens.pinnedButtonsMinHeight -> Dimens.drawingShort
        else -> Dimens.drawingSmall
    }
}

@Composable
fun hasRoomForRowDrawings(): Boolean {
    val density = LocalDensity.current
    val width = with(density) { LocalWindowInfo.current.containerSize.width.toDp() }
    return width >= Dimens.rowDrawingMinWidth && !isRowStacked(density.fontScale)
}
