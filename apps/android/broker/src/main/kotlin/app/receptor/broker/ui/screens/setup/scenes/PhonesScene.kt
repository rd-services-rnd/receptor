package app.receptor.broker.ui.screens.setup.scenes

import androidx.compose.ui.graphics.Color
import app.receptor.broker.ui.screens.setup.scenes.PetsScene.drawCat
import app.receptor.broker.ui.screens.setup.scenes.PetsScene.drawDog
import app.receptor.uikit.drawing.ScenePen
import app.receptor.uikit.drawing.at

internal object PhonesScene {
    fun ScenePen.drawTwo() {
        wash(colours.leaf)
        drawPhone(26f, colours.sand) { drawCat() }
        drawPhone(90f, colours.sky) { drawDog() }
    }

    fun ScenePen.drawSame() {
        wash(colours.leaf)
        moved(-34f) { drawPhone(90f, colours.sky) { drawDog() } }
        drawClock()
    }

    private fun ScenePen.drawPhone(x: Float, wallpaper: Color, drawPet: ScenePen.() -> Unit) {
        box(x, 5f, 44f, 76f, colours.ink, radius = 7f)
        box(x + 2.5f, 7.5f, 39f, 71f, wallpaper, radius = 5f)
        within(x + 2.5f, 7.5f, 39f, 71f, radius = 5f) { moved(0f, 12f) { resized(0.88f, at(x + 22f, 60f), drawPet) } }
        oval(x + 20.5f, 10f, 3f, 3f, colours.ink)
    }

    private fun ScenePen.drawClock() {
        oval(94f, 44f, 34f, 34f, colours.ink)
        oval(96.5f, 46.5f, 29f, 29f, colours.paper)
        curve(at(111f, 61f), at(111f, 56f), at(111f, 51f), 2.2f, colours.ink)
        curve(at(111f, 61f), at(114f, 63f), at(117f, 65f), 2.2f, colours.ink)
    }
}
