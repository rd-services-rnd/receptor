import SwiftUI

struct ActivityStack: View {
    @State private var path = NavigationPath()

    var body: some View {
        NavigationStack(path: $path) {
            ActivityView(selection: PushingSelection.build(onto: $path))
                .navigationDestination(for: ActivityRoute.self) { route in
                    ActivityDetailView(seq: route.seq)
                }
        }
    }
}
