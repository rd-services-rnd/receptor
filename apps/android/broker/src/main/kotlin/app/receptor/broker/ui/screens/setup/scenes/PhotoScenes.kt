package app.receptor.broker.ui.screens.setup.scenes

import app.receptor.uikit.drawing.ScenePen
import app.receptor.uikit.drawing.at

internal object PhotoScenes {
    fun ScenePen.drawFolder() {
        box(6f, 8f, 22f, 12f, colours.bark, radius = 3f)
        box(6f, 12f, 52f, 32f, colours.bark, radius = 3f)
        drawPhoto(10f, 5f)
        drawPhoto(26f, 3f)
        drawPhoto(42f, 6f)
        box(4f, 21f, 56f, 24f, colours.clay, radius = 3f)
    }

    fun ScenePen.drawPicked() {
        box(3f, 3f, 27f, 20f, colours.pine, radius = 3f)
        box(34f, 25f, 27f, 20f, colours.pine, radius = 3f)
        for (x in listOf(5f, 36f)) for (y in listOf(5f, 27f)) {
            box(x, y, 23f, 16f, colours.day, radius = 1.5f)
            shape(colours.moss, listOf(at(x + 2f, y + 16f), at(x + 11f, y + 6f), at(x + 21f, y + 16f)))
        }
        drawTick(26f, 19f)
        drawTick(57f, 41f)
    }

    private fun ScenePen.drawPhoto(x: Float, y: Float) {
        box(x, y, 14f, 22f, colours.paper, radius = 1.5f)
        box(x + 1.5f, y + 1.5f, 11f, 12f, colours.day)
        shape(colours.moss, listOf(at(x + 1.5f, y + 13.5f), at(x + 7f, y + 6f), at(x + 12.5f, y + 13.5f)))
    }

    private fun ScenePen.drawTick(x: Float, y: Float) {
        oval(x - 5f, y - 5f, 10f, 10f, colours.pine)
        curve(at(x - 2.4f, y), at(x - 1.5f, y + 1f), at(x - 0.6f, y + 1.8f), 1.4f, colours.paper)
        curve(at(x - 0.6f, y + 1.8f), at(x + 1f, y), at(x + 2.6f, y - 1.8f), 1.4f, colours.paper)
    }
}
