import ReceptorCore
import SwiftUI

struct SetupStopView: View {
    @Environment(SetupModel.self) private var setup
    let stop: Int
    @State private var latest: SetupFacts?

    var body: some View {
        let facts = setup.findFacts(at: stop)
        ZStack {
            if let shown = facts ?? latest {
                SetupPageView(facts: shown)
            }
        }
        .onChange(of: facts, initial: true) { _, facts in
            if let facts { latest = facts }
        }
        .toolbarVisibility(.hidden, for: .tabBar)
        .task { await setup.load() }
    }
}
