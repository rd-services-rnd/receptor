package app.receptor.broker.ui

import app.receptor.uikit.theme.ReceptorTheme
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.receptor.broker.R
import androidx.compose.ui.res.stringResource

@Composable
fun Mark(
    size: Dp = 24.dp,
    modifier: Modifier = Modifier,
    ring: Color = ReceptorTheme.colors.text,
    dot: Color = ReceptorTheme.colors.ok,
) {
    val description = stringResource(R.string.common_receptor)
    Canvas(modifier.size(size).semantics { contentDescription = description }) {
        val unit = this.size.minDimension / 48f
        val r = 20f * unit
        val c = Offset(24f * unit, 24f * unit)
        drawArc(
            color = ring,
            startAngle = -17f,
            sweepAngle = 304f,
            useCenter = false,
            topLeft = Offset(c.x - r, c.y - r),
            size = Size(2 * r, 2 * r),
            style = Stroke(width = 6f * unit),
        )
        drawCircle(color = dot, radius = 7f * unit, center = Offset(38.142f * unit, 9.858f * unit))
    }
}
