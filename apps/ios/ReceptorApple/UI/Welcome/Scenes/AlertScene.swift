enum AlertScene {
    static func draw(with pen: ScenePen) {
        pen.box(0, 0, 160, 84, SceneColour.leaf)
        pen.box(52, 8, 56, 90, radius: 9, SceneColour.ink)
        pen.box(55, 11, 50, 87, radius: 6.5, SceneColour.sky)
        pen.box(71, 14, 18, 4, radius: 2, SceneColour.ink)
        drawAlert(with: pen)
    }

    private static func drawAlert(with pen: ScenePen) {
        pen.box(35, 26, 90, 30, radius: 9, SceneColour.ink)
        pen.box(36.5, 27.5, 87, 27, radius: 7.5, SceneColour.paper)
        pen.oval(42, 33, 16, 16, SceneColour.pine)
        pen.curve(at(46.2, 41.2), at(47.8, 42.9), at(49, 44.2), width: 2.2, SceneColour.paper)
        pen.curve(at(49, 44.2), at(51.5, 41), at(54, 38), width: 2.2, SceneColour.paper)
        pen.box(64, 35, 42, 4, radius: 2, SceneColour.ink)
        pen.box(64, 43, 52, 3.5, radius: 1.75, SceneColour.mist)
    }
}
