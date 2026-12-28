import SwiftUI

struct HomeStack<Root: View>: View {
    let actions: HomeActions
    @Binding var path: NavigationPath
    @ViewBuilder let root: (@escaping (HomeRoute) -> Void) -> Root

    var body: some View {
        NavigationStack(path: $path) {
            root(open).homeDestinations(actions, open: open)
        }
    }

    private func open(_ route: HomeRoute) {
        path.append(route)
    }
}
