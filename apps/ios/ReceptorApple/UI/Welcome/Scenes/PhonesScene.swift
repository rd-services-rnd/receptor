import CoreGraphics
import SwiftUI

enum PhonesScene {
    static func draw(_ count: Int, with pen: ScenePen) {
        pen.box(0, 0, 160, 84, SceneColour.sky)
        pen.box(0, 70, 160, 14, SceneColour.sand)
        if count == 1 {
            drawPhone(with: pen, 46, SceneColour.leaf) { PetsScene.drawDog(with: pen.moved(x: -53, y: -4)) }
            drawClock(with: pen)
        } else {
            drawPhone(with: pen, 34, SceneColour.sand) { PetsScene.drawCat(with: pen.moved(x: 1, y: -4)) }
            drawPhone(with: pen, 88, SceneColour.leaf) { PetsScene.drawDog(with: pen.moved(x: -9, y: -4)) }
        }
    }

    private static func drawPhone(with pen: ScenePen, _ x: CGFloat, _ wallpaper: Color, picture: () -> Void) {
        pen.box(x, 5, 40, 74, radius: 7, SceneColour.ink)
        pen.box(x + 2.5, 7.5, 35, 69, radius: 5, wallpaper)
        picture()
        pen.box(x + 2.5, 71, 35, 5.5, radius: 2.5, SceneColour.paper)
        pen.box(x + 14, 10, 12, 3, radius: 1.5, SceneColour.ink)
    }

    private static func drawClock(with pen: ScenePen) {
        pen.oval(98, 34, 34, 34, SceneColour.slate)
        pen.oval(101, 37, 28, 28, SceneColour.paper)
        pen.curve(at(115, 51), at(115, 46), at(115, 42), width: 2, SceneColour.ink)
        pen.curve(at(115, 51), at(118, 52), at(122, 54), width: 2, SceneColour.ink)
        pen.box(103, 67, 5, 5, radius: 1.5, SceneColour.slate)
        pen.box(122, 67, 5, 5, radius: 1.5, SceneColour.slate)
    }
}

struct PhonesDrawing: View {
    let count: Int

    var body: some View {
        Canvas { context, canvas in
            PhonesScene.draw(count, with: ScenePen(context, canvas: canvas))
        }
        .aspectRatio(ScenePen.sizePt, contentMode: .fit)
        .accessibilityHidden(true)
    }
}
