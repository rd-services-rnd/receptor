package app.receptor.broker.ui.screens.setup.scenes

import app.receptor.uikit.drawing.ScenePen
import app.receptor.uikit.drawing.at

internal object PetsScene {
    fun ScenePen.draw() {
        wash(colours.leaf)
        box(20f, 8f, 56f, 66f, colours.paper, radius = 3f)
        box(25f, 13f, 46f, 46f, colours.sand)
        drawCat()
        box(20f, 59f, 56f, 15f, colours.paper, radius = 3f)
        box(84f, 12f, 56f, 66f, colours.paper, radius = 3f)
        box(89f, 17f, 46f, 46f, colours.sky)
        drawDog()
        box(84f, 63f, 56f, 15f, colours.paper, radius = 3f)
    }

    private fun ScenePen.drawCat() {
        oval(32f, 47f, 32f, 26f, colours.slate)
        shape(colours.slate, listOf(at(35f, 36f), at(35f, 18f), at(48f, 27f)))
        shape(colours.slate, listOf(at(61f, 36f), at(61f, 18f), at(48f, 27f)))
        oval(34f, 24f, 28f, 26f, colours.slate)
        oval(40f, 34f, 5f, 6f, colours.paper)
        oval(51f, 34f, 5f, 6f, colours.paper)
        oval(41.5f, 35f, 2.4f, 4f, colours.ink)
        oval(52.5f, 35f, 2.4f, 4f, colours.ink)
        shape(colours.clay, listOf(at(46f, 42f), at(50f, 42f), at(48f, 44.5f)))
        curve(at(39f, 44f), at(35f, 43f), at(31f, 44f), 0.8f, colours.paper)
        curve(at(57f, 44f), at(61f, 43f), at(65f, 44f), 0.8f, colours.paper)
    }

    private fun ScenePen.drawDog() {
        oval(96f, 51f, 32f, 26f, colours.clay)
        oval(98f, 27f, 28f, 28f, colours.clay)
        oval(92f, 28f, 10f, 21f, colours.bark)
        oval(122f, 28f, 10f, 21f, colours.bark)
        oval(104f, 41f, 16f, 13f, colours.paper)
        oval(109f, 42f, 6f, 4.5f, colours.ink)
        oval(104.5f, 35f, 3.4f, 3.8f, colours.ink)
        oval(116f, 35f, 3.4f, 3.8f, colours.ink)
        curve(at(109f, 49f), at(112f, 51.5f), at(115f, 49f), 1f, colours.ink)
    }
}
