import ReceptorCore
import SwiftUI
import Testing
import UIKit
import UserNotifications
@testable import Receptor

@MainActor
final class LaunchedApp {
    let assembly: AppAssembly
    let window: UIWindow
    private let temporary: TemporaryFolder
    private let delegate: (any UNUserNotificationCenterDelegate)?

    init(state: OwnerState) throws {
        let temporary = try TemporaryFolder()
        self.temporary = temporary
        #expect(FileOwnerStore(folder: temporary.folder).save(state))
        SharingConsent(folder: temporary.folder).save(.allow)
        delegate = UNUserNotificationCenter.current().delegate
        let launcher = AppLauncher(
            createFolder: { temporary.folder },
            isProtectedDataAvailable: { true },
            buildAssembly: { AppAssembly(folder: $0, providers: []) }
        )
        launcher.startIfReady()
        assembly = try #require(launcher.assembly)
        let scene = try #require(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
        window = UIWindow(windowScene: scene)
        window.rootViewController = UIHostingController(rootView: LaunchView(launcher: launcher).environment(\.horizontalSizeClass, .compact))
        window.isHidden = false
    }

    func close() {
        window.isHidden = true
        UNUserNotificationCenter.current().delegate = delegate
        temporary.delete()
    }

    var shownPageCount: Int? {
        window.rootViewController.flatMap(Self.findStack)?.viewControllers.count
    }

    private static func findStack(in controller: UIViewController) -> UINavigationController? {
        controller as? UINavigationController ?? controller.children.lazy.compactMap(findStack).first
    }
}
