package app.receptor.broker.ui.screens.setup.scenes

import app.receptor.uikit.drawing.ScenePen
import app.receptor.uikit.drawing.at

internal object StepsScene {
    fun ScenePen.draw() {
        wash(colours.sky)
        oval(76f, 8f, 18f, 18f, colours.sand)
        oval(-70f, 30f, 190f, 110f, colours.moss)
        oval(40f, 40f, 190f, 110f, colours.leaf)
        drawTree(24f)
        drawTree(42f)
        trail(
            Triple(at(66f, 86f), at(96f, 72f), at(121f, 41f)),
            Triple(at(118f, 86f), at(120f, 68f), at(126f, 41f)),
            colours.sand,
        )
        footprint(97f, 78f, 42f, 1.2f, isLeft = true, colours.ink)
        footprint(110f, 71f, 38f, 1.05f, isLeft = false, colours.ink)
        footprint(107f, 63f, 33f, 0.88f, isLeft = true, colours.ink)
        footprint(116.5f, 57f, 28f, 0.72f, isLeft = false, colours.ink)
        footprint(115.5f, 50.5f, 24f, 0.56f, isLeft = true, colours.ink)
        footprint(121f, 46.5f, 18f, 0.44f, isLeft = false, colours.ink)
        drawShoe()
    }

    private fun ScenePen.drawShoe() {
        trail(
            Triple(at(12f, 70f), at(12f, 56f), at(15f, 45f)),
            Triple(at(66f, 70f), at(62f, 56f), at(36f, 47f)),
            colours.clay,
        )
        oval(17f, 42f, 19f, 8f, colours.bark)
        curve(at(36f, 48f), at(33f, 51f), at(31f, 55f), 2f, colours.paper)
        curve(at(42f, 51f), at(39f, 54f), at(37f, 58f), 2f, colours.paper)
        curve(at(48f, 54f), at(45f, 57f), at(43f, 61f), 2f, colours.paper)
        box(10f, 68f, 58f, 7f, colours.paper, radius = 3.5f)
        box(10f, 72f, 58f, 3f, colours.slate, radius = 1.5f)
    }

    private fun ScenePen.drawTree(x: Float) {
        box(x - 1f, 24f, 2f, 12f, colours.bark)
        oval(x - 6f, 12f, 12f, 17f, colours.pine)
    }
}
