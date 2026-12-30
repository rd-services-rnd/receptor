import ReceptorCore
import Testing
@testable import Receptor

@MainActor
struct RequestNoticeWatchTests {
    @MainActor
    private final class Notices {
        var posted: [String] = []
        var removals = 0
        var isInFront = false
        var shownAskId: String?

        func buildWatch(presentGraceMs: Int64 = 1) -> RequestNoticeWatch {
            RequestNoticeWatch(
                post: { self.posted.append($0.id) },
                removeAll: { self.removals += 1 },
                isInFront: { self.isInFront },
                findShownAskId: { self.shownAskId },
                presentGraceMs: presentGraceMs
            )
        }

        func waitForPost() async throws {
            for _ in 0..<200 where posted.isEmpty { try await Task.sleep(for: .milliseconds(5)) }
        }
    }

    @Test func aRequestIsAnnouncedWithNoScreenOpen() async throws {
        let temporary = try TemporaryFolder()
        defer { temporary.delete() }
        let notices = Notices()
        let watch = notices.buildWatch()
        let model = OwnerModelAskTests.buildModel(folder: temporary.folder, biometric: CountingBiometric())
        model.onAskChange = { watch.handleAskChange($0) }
        let answer = Task { await model.ask(OwnerModelAskTests.buildAsk(id: "waiting")) }

        try await notices.waitForPost()
        #expect(notices.posted == ["waiting"])
        #expect(notices.removals == 0)

        model.declinePendingAsk(id: "waiting")
        #expect(await answer.value == .declined)
        #expect(notices.removals == 1)
    }

    @Test func aRequestTheOwnerIsLookingAtIsNotAnnounced() async throws {
        let notices = Notices()
        notices.isInFront = true
        notices.shownAskId = "seen"
        notices.buildWatch().handleAskChange(OwnerModelAskTests.buildAsk(id: "seen"))

        try await Task.sleep(for: .milliseconds(60))
        #expect(notices.posted.isEmpty)
    }

    @Test func aRequestAnsweredStraightAwayIsNotAnnounced() async throws {
        let notices = Notices()
        let watch = notices.buildWatch(presentGraceMs: 40)
        watch.handleAskChange(OwnerModelAskTests.buildAsk(id: "quick"))
        watch.handleAskChange(nil)

        try await Task.sleep(for: .milliseconds(120))
        #expect(notices.posted.isEmpty)
        #expect(notices.removals == 1)
    }
}
