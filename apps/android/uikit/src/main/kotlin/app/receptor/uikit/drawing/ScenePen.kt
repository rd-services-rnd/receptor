package app.receptor.uikit.drawing

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import app.receptor.uikit.theme.SceneColours

class ScenePen internal constructor(private val scope: DrawScope, private val visible: Rect, val colours: SceneColours) {
    fun wash(colour: Color, from: Float = visible.top) =
        scope.drawRect(colour, Offset(visible.left, from), Size(visible.width, visible.bottom - from))

    fun box(x: Float, y: Float, width: Float, height: Float, colour: Color, radius: Float = 0f) =
        scope.drawRoundRect(colour, Offset(x, y), Size(width, height), CornerRadius(radius))

    fun oval(x: Float, y: Float, width: Float, height: Float, colour: Color) =
        scope.drawOval(colour, Offset(x, y), Size(width, height))

    fun shape(colour: Color, points: List<Offset>) = scope.drawPath(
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

    fun moved(x: Float, y: Float = 0f, draw: ScenePen.() -> Unit) = scope.withTransform({ translate(x, y) }) { ScenePen(this, visible, colours).draw() }

    fun resized(scale: Float, around: Offset, draw: ScenePen.() -> Unit) = scope.withTransform({ scale(scale, scale, around) }) { ScenePen(this, visible, colours).draw() }

    fun within(x: Float, y: Float, width: Float, height: Float, radius: Float, draw: ScenePen.() -> Unit) {
        val edge = Path().apply { addRoundRect(RoundRect(Rect(Offset(x, y), Size(width, height)), CornerRadius(radius))) }
        scope.clipPath(edge) { ScenePen(this, visible, colours).draw() }
    }

    fun footprint(x: Float, y: Float, turnedDegrees: Float, scale: Float, isLeft: Boolean, colour: Color) = scope.withTransform({
        translate(x, y)
        rotate(turnedDegrees, Offset.Zero)
        scale(if (isLeft) -scale else scale, scale, Offset.Zero)
    }) {
        drawPath(sole, colour)
        drawPath(heel, colour)
    }

    private companion object {
        val sole = Path().apply {
            moveTo(-1.7f, 0f)
            cubicTo(-2.6f, -2.2f, -3.5f, -4.8f, -2.5f, -7f)
            cubicTo(-1.5f, -9.2f, 1.7f, -9f, 2.5f, -6.6f)
            cubicTo(3f, -4.6f, 2f, -2.2f, 1.6f, 0f)
            close()
        }

        val heel = Path().apply {
            moveTo(-1.7f, 1.2f)
            lineTo(1.7f, 1.2f)
            cubicTo(2.3f, 3.4f, 1.6f, 5f, 0f, 5f)
            cubicTo(-1.6f, 5f, -2.3f, 3.4f, -1.7f, 1.2f)
            close()
        }
    }
}

fun at(x: Float, y: Float): Offset = Offset(x, y)
