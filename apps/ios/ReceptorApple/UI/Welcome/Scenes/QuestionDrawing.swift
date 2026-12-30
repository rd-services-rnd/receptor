import ReceptorCore
import SwiftUI

struct QuestionDrawing: View {
    let scene: SetupQuestion.Scene

    var body: some View {
        Canvas { context, canvas in
            let pen = ScenePen(context, canvas: canvas)
            switch scene {
            case .calendar: CalendarScene.draw(with: pen)
            case .pets: PetsScene.draw(with: pen)
            case .steps: StepsScene.draw(with: pen)
            }
        }
        .aspectRatio(ScenePen.sizePt, contentMode: .fit)
        .accessibilityHidden(true)
    }
}
