import Foundation
import ReceptorCore
import Testing
import UIKit
@testable import Receptor

@MainActor
final class RefreshOffTests {
    private let temporary: TemporaryFolder
    private let scenario: ProblemsScenario

    init() throws {
        temporary = try TemporaryFolder()
        scenario = ProblemsScenario(folder: temporary.folder)
    }

    deinit {
        temporary.delete()
    }

    private var isShown: Bool {
        scenario.problems.facts.shouldShowRefreshOff(canTell: true)
    }

    private func waitUntilShown(is expected: Bool) async throws {
        for _ in 0..<200 where isShown != expected {
            try await Task.sleep(for: .milliseconds(10))
        }
        #expect(isShown == expected)
    }

    @Test func theCardFollowsTheSettingWhileHomeIsOpen() async throws {
        scenario.problems.checkOn(WakeReading.changes)
        #expect(!isShown)

        scenario.backgroundRefresh = .off
        NotificationCenter.default.post(name: UIApplication.backgroundRefreshStatusDidChangeNotification, object: nil)
        try await waitUntilShown(is: true)

        scenario.backgroundRefresh = .on
        NotificationCenter.default.post(name: UIApplication.backgroundRefreshStatusDidChangeNotification, object: nil)
        try await waitUntilShown(is: false)
    }

    @Test func lowPowerModeHidesTheCardWhileHomeIsOpen() async throws {
        scenario.problems.checkOn(WakeReading.changes)
        scenario.backgroundRefresh = .off
        await scenario.problems.check()
        #expect(isShown)

        scenario.isLowPowerOn = true
        NotificationCenter.default.post(name: .NSProcessInfoPowerStateDidChange, object: nil)
        try await waitUntilShown(is: false)

        scenario.isLowPowerOn = false
        NotificationCenter.default.post(name: .NSProcessInfoPowerStateDidChange, object: nil)
        try await waitUntilShown(is: true)
    }

    @Test func theSettingIsNeverNotified() async {
        scenario.backgroundRefresh = .off
        await scenario.problems.check()
        await scenario.checkAfter(ms: ProblemsScenario.settleMs)

        #expect(isShown)
        #expect(scenario.centre.added.isEmpty)
    }
}
