enum CalendarScene {
    static func draw(with pen: ScenePen) {
        pen.box(0, 0, 160, 84, SceneColour.sky)
        pen.box(0, 68, 160, 16, SceneColour.sand)
        drawMug(with: pen)
        drawPlant(with: pen)
        pen.shape([at(56, 74), at(62, 20), at(98, 20), at(104, 74)], SceneColour.ink)
        pen.box(48, 14, 64, 56, radius: 4, SceneColour.paper)
        pen.box(48, 14, 64, 14, radius: 4, SceneColour.clay)
        pen.box(48, 22, 64, 6, SceneColour.clay)
        pen.box(62, 9, 3, 10, radius: 1.5, SceneColour.ink)
        pen.box(95, 9, 3, 10, radius: 1.5, SceneColour.ink)
        pen.grid(53.5, 33, columns: 6, rows: 4, step: 9, side: 7, SceneColour.mist)
        pen.box(62.5, 33, 7, 7, radius: 1, SceneColour.moss)
        pen.box(89.5, 42, 16, 7, radius: 1, SceneColour.clay)
        pen.box(71.5, 51, 7, 7, radius: 1, SceneColour.slate)
        pen.box(53.5, 60, 16, 7, radius: 1, SceneColour.moss)
    }

    private static func drawMug(with pen: ScenePen) {
        pen.curve(at(18, 58), at(8, 62), at(18, 68), width: 2.5, SceneColour.slate)
        pen.box(17, 54, 18, 19, radius: 3, SceneColour.slate)
        pen.curve(at(23, 49), at(19, 44), at(23, 39), width: 1.6, SceneColour.paper)
        pen.curve(at(29, 49), at(25, 44), at(29, 39), width: 1.6, SceneColour.paper)
    }

    private static func drawPlant(with pen: ScenePen) {
        pen.curve(at(135, 58), at(136, 42), at(134, 28), width: 6, SceneColour.moss)
        pen.curve(at(134, 58), at(126, 50), at(123, 38), width: 6, SceneColour.moss)
        pen.curve(at(136, 58), at(145, 50), at(147, 37), width: 6, SceneColour.moss)
        pen.shape([at(124, 57), at(146, 57), at(143, 74), at(127, 74)], SceneColour.clay)
    }
}
