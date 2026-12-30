import CoreGraphics

enum StepsScene {
    static func draw(with pen: ScenePen) {
        pen.box(0, 0, 160, 84, SceneColour.sky)
        pen.oval(76, 8, 18, 18, SceneColour.sand)
        pen.oval(-70, 30, 190, 110, SceneColour.moss)
        pen.oval(40, 40, 190, 110, SceneColour.leaf)
        drawTree(with: pen, 24, 24)
        drawTree(with: pen, 42, 24)
        pen.trail([at(66, 86), at(96, 72), at(121, 41)], [at(118, 86), at(120, 68), at(126, 41)], SceneColour.sand)
        pen.footprint(86, 80, turnedDegrees: 50, scale: 1.05, SceneColour.ink)
        pen.footprint(103, 74, turnedDegrees: 42, scale: 0.95, SceneColour.ink)
        pen.footprint(101, 65, turnedDegrees: 40, scale: 0.8, SceneColour.ink)
        pen.footprint(113, 60, turnedDegrees: 30, scale: 0.68, SceneColour.ink)
        pen.footprint(112, 53, turnedDegrees: 32, scale: 0.54, SceneColour.ink)
        pen.footprint(119, 48.5, turnedDegrees: 20, scale: 0.42, SceneColour.ink)
        drawShoe(with: pen)
    }

    private static func drawShoe(with pen: ScenePen) {
        pen.trail([at(12, 70), at(12, 56), at(15, 45)], [at(66, 70), at(62, 56), at(36, 47)], SceneColour.clay)
        pen.oval(17, 42, 19, 8, SceneColour.bark)
        pen.curve(at(36, 48), at(33, 51), at(31, 55), width: 2, SceneColour.paper)
        pen.curve(at(42, 51), at(39, 54), at(37, 58), width: 2, SceneColour.paper)
        pen.curve(at(48, 54), at(45, 57), at(43, 61), width: 2, SceneColour.paper)
        pen.box(10, 68, 58, 7, radius: 3.5, SceneColour.paper)
        pen.box(10, 72, 58, 3, radius: 1.5, SceneColour.slate)
    }

    private static func drawTree(with pen: ScenePen, _ x: CGFloat, _ y: CGFloat) {
        pen.box(x - 1, y, 2, 12, SceneColour.bark)
        pen.oval(x - 6, y - 12, 12, 17, SceneColour.pine)
    }
}
