import ReceptorCore
import SwiftUI
import Testing
import UIKit
import UserNotifications
@testable import Receptor

@MainActor
struct FirstPageTests {
    private static let layoutPasses = 20

    private func listTabBarSightings(in state: OwnerState) async throws -> [Bool] {
        let temporary = try TemporaryFolder()
        defer { temporary.delete() }
        #expect(FileOwnerStore(folder: temporary.folder).save(state))
        SharingConsent(folder: temporary.folder).save(.allow)
        let centre = UNUserNotificationCenter.current()
        let delegate = centre.delegate
        defer { centre.delegate = delegate }
        let launcher = AppLauncher(
            createFolder: { temporary.folder },
            isProtectedDataAvailable: { true },
            buildAssembly: { AppAssembly(folder: $0, providers: []) }
        )
        launcher.startIfReady()
        let scene = try #require(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
        let window = UIWindow(windowScene: scene)
        window.rootViewController = UIHostingController(rootView: LaunchView(launcher: launcher).environment(\.horizontalSizeClass, .compact))
        window.isHidden = false
        defer { window.isHidden = true }
        var sightings: [Bool] = []
        for _ in 0..<Self.layoutPasses {
            window.layoutIfNeeded()
            sightings.append(Self.hasTabBar(window))
            try await Task.sleep(for: .milliseconds(25))
        }
        return sightings
    }

    private static func hasTabBar(_ view: UIView) -> Bool {
        view is UITabBar || view.subviews.contains(where: hasTabBar)
    }

    @Test func anOwnerWhoIsNotSetUpNeverSeesHomeFirst() async throws {
        #expect(try await !listTabBarSightings(in: .initial).contains(true))
    }

    @Test func anOwnerWhoIsSetUpStartsOnHome() async throws {
        #expect(try await listTabBarSightings(in: .initial.with(hasFinishedWelcome: true)).last == true)
    }
}
