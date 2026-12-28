import SwiftUI
import WidgetKit

struct PauseControl: ControlWidget {
    static let kind = "app.receptor.ios.pause"

    var body: some ControlWidgetConfiguration {
        StaticControlConfiguration(kind: Self.kind) {
            ControlWidgetButton(action: PauseReceptorIntent()) {
                Label("Pause Receptor", systemImage: "pause.circle")
            }
        }
        .displayName("Pause Receptor")
        .description("Stops every agent at once.")
    }
}
