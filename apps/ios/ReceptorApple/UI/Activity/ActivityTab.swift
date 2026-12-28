import SwiftUI

struct ActivityTab: View {
    @State private var selection: ActivityRoute?

    var body: some View {
        ListDetailTab(selection: selection) {
            ActivityView(selection: $selection)
        } detail: {
            if let selection {
                ActivityDetailView(seq: selection.seq)
            } else {
                ContentUnavailableView("Choose an entry", systemImage: "clock")
                    .background(ReceptorPalette.bg)
            }
        }
    }
}
