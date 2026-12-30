package app.receptor.uikit.drawing

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import app.receptor.uikit.theme.SceneColours

class ScenePen internal constructor(private val scope: DrawScope, private val visible: Rect, val colours: SceneColours) {
    fun wash(colour: Color, from: Float = visible.top) =
        scope.drawRect(colour, Offset(visible.left, from), Size(visible.width, visible.bottom - from))

    fun box(x: Float, y: Float, width: Float, height: Float, colour: Color, radius: Float = 0f) =
        scope.drawRoundRect(colour, Offset(x, y), Size(width, height), CornerRadius(radius))

    fun oval(x: Float, y: Float, width: Float, height: Float, colour: Color) =
        scope.drawOval(colour, Offset(x, y), Size(width, height))

    fun shape(colour: Color, vararg points: Offset) = scope.drawPath(
        Path().apply {
            points.forEachIndexed { index, point -> if (index == 0) moveTo(point.x, point.y) else lineTo(point.x, point.y) }
            close()
        },
        colour,
    )

    fun curve(start: Offset, bend: Offset, end: Offset, width: Float, colour: Color) = scope.drawPath(
        Path().apply {
            moveTo(start.x, start.y)
            quadraticTo(bend.x, bend.y, end.x, end.y)
        },
        colour,
        style = Stroke(width, cap = StrokeCap.Round),
    )

    fun trail(left: Triple<Offset, Offset, Offset>, right: Triple<Offset, Offset, Offset>, colour: Color) = scope.drawPath(
        Path().apply {
            moveTo(left.first.x, left.first.y)
            quadraticTo(left.second.x, left.second.y, left.third.x, left.third.y)
            lineTo(right.third.x, right.third.y)
            quadraticTo(right.second.x, right.second.y, right.first.x, right.first.y)
            close()
        },
        colour,
    )

    fun footprint(x: Float, y: Float, turnedDegrees: Float, scale: Float, colour: Color) = scope.withTransform({
        translate(x, y)
        rotate(turnedDegrees, Offset.Zero)
        scale(scale, scale, Offset.Zero)
    }) {
        drawOval(colour, Offset(-2.2f, -5.5f), Size(4.4f, 7f))
        drawOval(colour, Offset(-1.6f, 2.2f), Size(3.2f, 3.4f))
    }
}

fun at(x: Float, y: Float): Offset = Offset(x, y)
