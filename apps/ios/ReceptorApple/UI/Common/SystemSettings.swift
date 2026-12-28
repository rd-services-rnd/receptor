import SwiftUI
import UIKit

enum SystemSettings {
    case app
    case notifications

    @MainActor
    var address: String {
        switch self {
        case .app: UIApplication.openSettingsURLString
        case .notifications: UIApplication.openNotificationSettingsURLString
        }
    }

    @MainActor
    static func open(_ page: SystemSettings, with openURL: OpenURLAction) {
        guard let url = URL(string: page.address) else {
            return
        }
        openURL(url)
    }
}
