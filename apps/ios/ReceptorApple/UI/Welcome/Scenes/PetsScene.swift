enum PetsScene {
    static func draw(with pen: ScenePen) {
        pen.box(0, 0, 160, 84, SceneColour.leaf)
        pen.box(20, 8, 56, 66, radius: 3, SceneColour.paper)
        pen.box(25, 13, 46, 46, SceneColour.sand)
        drawCat(with: pen)
        pen.box(20, 59, 56, 15, radius: 3, SceneColour.paper)
        pen.box(84, 12, 56, 66, radius: 3, SceneColour.paper)
        pen.box(89, 17, 46, 46, SceneColour.sky)
        drawDog(with: pen)
        pen.box(84, 63, 56, 15, radius: 3, SceneColour.paper)
    }

    private static func drawCat(with pen: ScenePen) {
        pen.oval(32, 47, 32, 26, SceneColour.slate)
        pen.shape([at(35, 36), at(35, 18), at(48, 27)], SceneColour.slate)
        pen.shape([at(61, 36), at(61, 18), at(48, 27)], SceneColour.slate)
        pen.oval(34, 24, 28, 26, SceneColour.slate)
        pen.oval(40, 34, 5, 6, SceneColour.paper)
        pen.oval(51, 34, 5, 6, SceneColour.paper)
        pen.oval(41.5, 35, 2.4, 4, SceneColour.ink)
        pen.oval(52.5, 35, 2.4, 4, SceneColour.ink)
        pen.shape([at(46, 42), at(50, 42), at(48, 44.5)], SceneColour.clay)
        pen.curve(at(39, 44), at(35, 43), at(31, 44), width: 0.8, SceneColour.paper)
        pen.curve(at(57, 44), at(61, 43), at(65, 44), width: 0.8, SceneColour.paper)
    }

    private static func drawDog(with pen: ScenePen) {
        pen.oval(96, 51, 32, 26, SceneColour.clay)
        pen.oval(98, 27, 28, 28, SceneColour.clay)
        pen.oval(92, 28, 10, 21, SceneColour.bark)
        pen.oval(122, 28, 10, 21, SceneColour.bark)
        pen.oval(104, 41, 16, 13, SceneColour.paper)
        pen.oval(109, 42, 6, 4.5, SceneColour.ink)
        pen.oval(104.5, 35, 3.4, 3.8, SceneColour.ink)
        pen.oval(116, 35, 3.4, 3.8, SceneColour.ink)
        pen.curve(at(109, 49), at(112, 51.5), at(115, 49), width: 1, SceneColour.ink)
    }
}
