import ReceptorCore
import SwiftUI

struct ChooseAppView: View {
    @Environment(SetupModel.self) private var setup

    var body: some View {
        List {
            SetupWaitingSection()
            Section {
                ScreenHeading(title: "Which AI app do you use?")
                    .bareRow()
            }
            Section {
                ForEach(ConnectApp.allCases) { app in
                    ChevronButton(action: { setup.change { $0.choosing(.app(app)) } }) {
                        TwoLineText(title: app.label, detail: app.planNote)
                    }
                    .accessibilityIdentifier(ScreenIds.connectApp(app.rawValue))
                }
            }
        }
        .receptorList(startsWith: .bareRow)
    }
}
