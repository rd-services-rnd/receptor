import SwiftUI
import WidgetKit

@main
struct ReceptorWidgetBundle: WidgetBundle {
    var body: some Widget {
        StatusWidget()
        PauseControl()
        WakeCard()
    }
}
