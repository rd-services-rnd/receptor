import Testing
import UIKit
@testable import Receptor

@MainActor
struct AppActivityTests {
    private func isActive(_ states: [UIApplication.State]) async -> Bool {
        await AppActivityFixture.build(states).waitUntilActive()
    }

    @Test func waitsWhileFaceIdLeavesTheAppInactive() async {
        #expect(await isActive([.inactive, .inactive, .active]))
    }

    @Test func givesUpInTheBackgroundOrWhenTheAppStaysInactive() async {
        #expect(await !isActive([.background, .active]))
        #expect(await !isActive([.inactive]))
    }
}
