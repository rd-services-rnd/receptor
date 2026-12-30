import ReceptorCore
import SwiftUI

struct QuestionDrawing: View {
    let scene: SetupQuestion.Scene

    var body: some View {
        SceneDrawing { pen in
            switch scene {
            case .calendar: CalendarScene.draw(with: pen)
            case .pets: PetsScene.draw(with: pen)
            case .steps: StepsScene.draw(with: pen)
            }
        }
    }
}
