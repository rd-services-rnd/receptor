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
            guard route != nil else { return }
            path = openedPath
            address.returnRoute = nil
        }
        .onHomeOpening {
            path = NavigationPath()
        }
    }

    private var openedPath: NavigationPath {
        address.returnRoute.map { NavigationPath([$0]) } ?? path
    }

    private var shownPath: Binding<NavigationPath> {
        let stops = setup.pushedStops
        let opened = openedPath
        return Binding(
            get: {
                stops.reduce(into: opened) { shown, stop in
                    shown.append(HomeRoute.setup(stop: stop))
                }
            },
            set: { next in
                setup.keepPushed(max(0, next.count - opened.count))
                if stops.isEmpty || next.count < opened.count { path = next }
            }
        )
    }
}
