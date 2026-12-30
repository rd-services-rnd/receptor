package app.receptor.broker.ui.screens.setup.scenes

import app.receptor.uikit.drawing.ScenePen
import app.receptor.uikit.drawing.at

internal object ScreenTimeScene {
    fun ScenePen.draw() {
        wash(colours.sky)
        wash(colours.sand, from = 68f)
        drawClock()
        drawPlant()
        drawPhone()
    }

    private fun ScenePen.drawPhone() {
        box(60f, 5f, 40f, 72f, colours.ink, radius = 6f)
        box(63f, 9f, 34f, 64f, colours.paper, radius = 3f)
        box(68f, 15f, 17f, 3f, colours.mist, radius = 1.5f)
        box(68f, 21f, 10f, 3f, colours.mist, radius = 1.5f)
        box(68f, 50f, 6f, 16f, colours.moss, radius = 2f)
        box(77f, 32f, 6f, 34f, colours.clay, radius = 2f)
        box(86f, 42f, 6f, 24f, colours.slate, radius = 2f)
    }

    private fun ScenePen.drawClock() {
        curve(at(22f, 68f), at(20f, 71f), at(18f, 74f), 3f, colours.bark)
        curve(at(42f, 68f), at(44f, 71f), at(46f, 74f), 3f, colours.bark)
        oval(16f, 37f, 12f, 10f, colours.bark)
        oval(36f, 37f, 12f, 10f, colours.bark)
        oval(15f, 40f, 34f, 34f, colours.clay)
        oval(19f, 44f, 26f, 26f, colours.paper)
        curve(at(32f, 57f), at(32f, 53f), at(32f, 49f), 1.8f, colours.ink)
        curve(at(32f, 57f), at(35f, 58.5f), at(38f, 60f), 1.8f, colours.ink)
    }

    private fun ScenePen.drawPlant() {
        curve(at(127f, 58f), at(128f, 42f), at(126f, 28f), 6f, colours.moss)
        curve(at(126f, 58f), at(118f, 50f), at(115f, 38f), 6f, colours.moss)
        curve(at(128f, 58f), at(137f, 50f), at(139f, 37f), 6f, colours.moss)
        shape(colours.slate, listOf(at(116f, 57f), at(138f, 57f), at(135f, 74f), at(119f, 74f)))
    }
}
