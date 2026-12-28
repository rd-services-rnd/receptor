import UIKit
@testable import Receptor

@MainActor
enum AppActivityFixture {
    private final class States {
        private var left: [UIApplication.State]
        private let onInactive: () -> Void

        init(_ states: [UIApplication.State], onInactive: @escaping () -> Void) {
            left = states
            self.onInactive = onInactive
        }

        func next() -> UIApplication.State {
            let state = left.count > 1 ? left.removeFirst() : left[0]
            if state == .inactive {
                onInactive()
            }
            return state
        }
    }

    static func build(_ states: [UIApplication.State], onInactive: @escaping () -> Void = {}) -> AppActivity {
        let states = States(states, onInactive: onInactive)
        return AppActivity(readState: states.next, checkEvery: .milliseconds(1))
    }
}
