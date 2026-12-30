package app.receptor.uikit.drawing

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.withTransform
import app.receptor.uikit.theme.ReceptorTheme

class Scene(internal val size: Size, internal val draw: ScenePen.() -> Unit)

@Composable
fun SceneDrawing(scene: Scene, modifier: Modifier = Modifier) {
    val colours = ReceptorTheme.scenes
    Canvas(modifier.clipToBounds()) {
        val scale = minOf(size.width / scene.size.width, size.height / scene.size.height)
        val left = (size.width - scene.size.width * scale) / 2
        val top = (size.height - scene.size.height * scale) / 2
        val visible = Rect(Offset(-left / scale, -top / scale), size / scale)
        withTransform({
            translate(left, top)
            scale(scale, scale, Offset.Zero)
        }) { ScenePen(this, visible, colours).run(scene.draw) }
    }
}
