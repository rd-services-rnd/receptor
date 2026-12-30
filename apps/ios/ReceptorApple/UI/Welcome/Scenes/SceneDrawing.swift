import SwiftUI

struct SceneDrawing: View {
    let draw: (ScenePen) -> Void

    var body: some View {
        Canvas { context, canvas in
            draw(ScenePen(context, canvas: canvas))
        }
        .aspectRatio(ScenePen.sizePt, contentMode: .fit)
        .accessibilityHidden(true)
    }
}
