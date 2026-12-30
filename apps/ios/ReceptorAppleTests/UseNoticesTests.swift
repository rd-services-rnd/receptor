import ReceptorCore
import Testing
import UIKit
@testable import Receptor

@MainActor
struct UseNoticesTests {
    private final class Shown {
        var steps: [String] = []
    }

    @Test func theNoticeSaysWhatTheCardSaysAndMakesNoSound() {
        let notice = UseNotice.build(agentName: "Sample", ability: .calendar, deviceName: "iPhone")
        #expect(notice.title == "Sample is using this iPhone")
        #expect(notice.body == IosAbility.calendar.label)
        #expect(notice.isSilent)
        #expect(!ConnectedNotice.build(agentId: "a", agentName: "Sample").isSilent)
    }

    @Test func theNoticeGoesWhenItsTimeEnds() async throws {
        let shown = Shown()
        let notices = UseNotices(
            post: { shown.steps.append($0.title) }, remove: { shown.steps.append("removed") },
            hold: BackgroundGrace(budgetMs: 50, findTimeLeftMs: { nil }, start: { _ in UIBackgroundTaskIdentifier(rawValue: 1) }, stop: { _ in })
        )
        await notices.show(.build(agentName: "Sample", ability: .calendar, deviceName: "iPhone"))
        for _ in 0..<100 where shown.steps.count < 2 { try await Task.sleep(for: .milliseconds(20)) }
        #expect(shown.steps == ["Sample is using this iPhone", "removed"])
    }
}
