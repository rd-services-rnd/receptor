package app.receptor.broker.ui.screens.setup.scenes

import app.receptor.uikit.drawing.ScenePen
import app.receptor.uikit.drawing.at

internal object HandOverScene {
    fun ScenePen.draw() {
        wash(colours.sky)
        wash(colours.sand, from = 68f)
        drawBrowser()
        drawPhone()
        drawArrow()
    }

    private fun ScenePen.drawPhone() {
        box(18f, 12f, 34f, 64f, colours.ink, radius = 6f)
        box(21f, 16f, 28f, 56f, colours.paper, radius = 3f)
        box(25f, 22f, 14f, 3f, colours.mist, radius = 1.5f)
        box(25f, 28f, 20f, 3f, colours.mist, radius = 1.5f)
        box(25f, 58f, 20f, 8f, colours.clay, radius = 4f)
    }

    private fun ScenePen.drawBrowser() {
        box(82f, 14f, 66f, 54f, colours.ink, radius = 5f)
        box(84f, 16f, 62f, 50f, colours.paper, radius = 3.5f)
        box(84f, 16f, 62f, 11f, colours.mist, radius = 3.5f)
        oval(88f, 19.5f, 4f, 4f, colours.clay)
        oval(94f, 19.5f, 4f, 4f, colours.moss)
        box(102f, 19f, 39f, 5f, colours.paper, radius = 2.5f)
        box(92f, 34f, 34f, 4f, colours.mist, radius = 2f)
        box(92f, 41f, 46f, 3f, colours.mist, radius = 1.5f)
        box(92f, 47f, 40f, 3f, colours.mist, radius = 1.5f)
        box(92f, 54f, 22f, 8f, colours.pine, radius = 4f)
    }

    private fun ScenePen.drawArrow() {
        curve(at(57f, 46f), at(65f, 36f), at(75f, 41f), 2.6f, colours.pine)
        curve(at(75f, 41f), at(73f, 38f), at(71f, 35f), 2.6f, colours.pine)
        curve(at(75f, 41f), at(71f, 42f), at(67.5f, 43f), 2.6f, colours.pine)
    }
}
