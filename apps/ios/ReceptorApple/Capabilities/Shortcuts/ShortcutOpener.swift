import Foundation
import UIKit

enum ShortcutHandoff: Sendable, Equatable {
    case opened
    case notForeground
    case refused
}

protocol ShortcutOpener: Sendable {
    func openIfForeground(_ url: URL) async -> ShortcutHandoff
}

@MainActor
struct SystemShortcutOpener: ShortcutOpener {
    var activity = AppActivity()
    var openInSystem: @MainActor (URL) async -> Bool = { await UIApplication.shared.open($0) }

    func openIfForeground(_ url: URL) async -> ShortcutHandoff {
        guard await activity.waitUntilActive() else {
            return .notForeground
        }
        return await openInSystem(url) ? .opened : .refused
    }
}
