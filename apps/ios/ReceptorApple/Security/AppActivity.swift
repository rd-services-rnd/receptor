import UIKit

@MainActor
struct AppActivity {
    static let maxChecks = 50

    var readState: () -> UIApplication.State = { UIApplication.shared.applicationState }
    var checkEvery: Duration = .milliseconds(100)

    func waitUntilActive() async -> Bool {
        for _ in 0..<Self.maxChecks {
            let state = readState()
            guard state == .inactive else {
                return state == .active
            }
            try? await Task.sleep(for: checkEvery)
        }
        return false
    }
}
