package app.receptor.broker.ui.screens.setup.scenes

import app.receptor.uikit.drawing.ScenePen
import app.receptor.uikit.drawing.at

internal object AlertScene {
    fun ScenePen.draw() {
        wash(colours.leaf)
        box(52f, 8f, 56f, 90f, colours.ink, radius = 9f)
        box(55f, 11f, 50f, 87f, colours.sky, radius = 6.5f)
        oval(78.5f, 14f, 3f, 3f, colours.ink)
        drawAlert()
    }

    private fun ScenePen.drawAlert() {
        box(35f, 26f, 90f, 30f, colours.ink, radius = 9f)
        box(36.5f, 27.5f, 87f, 27f, colours.paper, radius = 7.5f)
        oval(42f, 33f, 16f, 16f, colours.pine)
        curve(at(46.2f, 41.2f), at(47.8f, 42.9f), at(49f, 44.2f), 2.2f, colours.paper)
        curve(at(49f, 44.2f), at(51.5f, 41f), at(54f, 38f), 2.2f, colours.paper)
        box(64f, 35f, 42f, 4f, colours.ink, radius = 2f)
        box(64f, 43f, 52f, 3.5f, colours.mist, radius = 1.75f)
    }
}
