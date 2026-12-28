import SwiftUI

struct HomeTab: View {
    @Environment(AddressModel.self) private var address
    @State private var path = NavigationPath()
    let actions: HomeActions

    var body: some View {
        HomeStack(actions: actions, path: $path) { open in
            HomeView(actions: actions, open: open)
        }
        .onChange(of: address.returnRoute, initial: true) { _, route in
            guard let route else { return }
            path = NavigationPath([route])
            address.returnRoute = nil
        }
        .onHomeOpening {
            path = NavigationPath()
        }
    }
}
