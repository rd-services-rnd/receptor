import ReceptorCore
import Testing
import UIKit
@testable import Receptor

@MainActor
struct FirstPageTests {
    private static let layoutPasses = 20

    private func listTabBarSightings(in state: OwnerState) async throws -> [Bool] {
        let app = try LaunchedApp(state: state)
        defer { app.close() }
        var sightings: [Bool] = []
        for _ in 0..<Self.layoutPasses {
            app.window.layoutIfNeeded()
            sightings.append(Self.hasTabBar(app.window))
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
