import Foundation
import ReceptorCore
import UIKit

struct HealthFileSweep: Sendable {
    let files: HealthFiles
    let readState: @Sendable () -> OwnerState
    let clock: any Clock

    func run() {
        files.sweep(readState(), nowMs: clock.nowMs())
    }

    @MainActor
    func watchForeground(_ centre: NotificationCenter = .default) {
        _ = centre.addObserver(forName: UIApplication.didBecomeActiveNotification, object: nil, queue: nil) { _ in
            run()
        }
    }
}
