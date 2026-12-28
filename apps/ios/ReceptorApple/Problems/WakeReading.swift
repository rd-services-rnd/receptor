import ReceptorCore
import UIKit

@MainActor
enum WakeReading {
    static let changes: [Notification.Name] = [
        .NSProcessInfoPowerStateDidChange,
        UIApplication.backgroundRefreshStatusDidChangeNotification,
    ]

    static var isLowPowerOn: Bool {
        ProcessInfo.processInfo.isLowPowerModeEnabled
    }

    static var backgroundRefresh: BackgroundRefresh {
        toBackgroundRefresh(UIApplication.shared.backgroundRefreshStatus)
    }

    static func toBackgroundRefresh(_ status: UIBackgroundRefreshStatus) -> BackgroundRefresh {
        switch status {
        case .available: .on
        case .denied: .off
        case .restricted: .restricted
        @unknown default: .restricted
        }
    }
}
