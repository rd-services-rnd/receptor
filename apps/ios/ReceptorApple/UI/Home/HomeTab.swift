import SwiftUI

struct HomeTab: View {
    @Environment(AddressModel.self) private var address
    @Environment(SetupModel.self) private var setup
    @State private var path = NavigationPath()
    let actions: HomeActions

    var body: some View {
        HomeStack(actions: actions, path: shownPath) { open in
            if setup.isFirstLaunch {
                SetupStopView(stop: 0)
            } else {
                HomeView(actions: actions, open: open)
            }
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

    private var shownPath: Binding<NavigationPath> {
        let stops = setup.pushedStops
        return Binding(
            get: {
                stops.reduce(into: path) { shown, stop in
                    shown.append(HomeRoute.setup(stop: stop))
                }
            },
            set: { next in
                setup.keepPushed(max(0, next.count - path.count))
                if stops.isEmpty || next.count < path.count { path = next }
            }
        )
    }
}
