import UIKit

@MainActor
enum CoveredScreen {
    static func isCovered() -> Bool {
        UIApplication.shared.connectedScenes
            .compactMap { $0 as? UIWindowScene }
            .flatMap(\.windows)
            .contains { window in window.rootViewController.map(isCovered) ?? false }
    }

    private static func isCovered(_ controller: UIViewController) -> Bool {
        controller.presentedViewController != nil || controller.children.contains(where: isCovered)
    }
}
