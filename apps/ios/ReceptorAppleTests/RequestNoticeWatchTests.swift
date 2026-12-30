import ReceptorCore
import Testing
import UIKit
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

    @Test func leavingWhileARequestIsShownAnnouncesItOnce() async throws {
        let notices = Notices()
        notices.isInFront = true
        notices.shownAskId = "left"
        let watch = notices.buildWatch()
        let centre = NotificationCenter()
        watch.watchLeaving(centre: centre)
        watch.handleAskChange(OwnerModelAskTests.buildAsk(id: "left"))
        try await Task.sleep(for: .milliseconds(60))
        #expect(notices.posted.isEmpty)

        for _ in 0..<2 {
            centre.post(name: UIApplication.didEnterBackgroundNotification, object: nil)
            try await notices.waitForPost()
        }
        try await Task.sleep(for: .milliseconds(60))
        #expect(notices.posted == ["left"])
    }

    @Test(arguments: [true, false])
    func aRequestAroundTheMomentOfLeavingIsAnnouncedOnce(arrivesFirst: Bool) async throws {
        let notices = Notices()
        notices.isInFront = arrivesFirst
        let centre = NotificationCenter()
        let watch = notices.buildWatch(presentGraceMs: 40)
        watch.watchLeaving(centre: centre)
        let steps = [
            { watch.handleAskChange(OwnerModelAskTests.buildAsk(id: "close")) },
            {
                notices.isInFront = false
                centre.post(name: UIApplication.didEnterBackgroundNotification, object: nil)
            },
        ]
        for step in arrivesFirst ? steps : steps.reversed() { step() }

        try await Task.sleep(for: .milliseconds(200))
        #expect(notices.posted == ["close"])
    }

    @Test func aRequestAnnouncedWhileUnseenIsNotAnnouncedAgainOnLeaving() async throws {
        let notices = Notices()
        notices.isInFront = true
        let watch = notices.buildWatch()
        watch.handleAskChange(OwnerModelAskTests.buildAsk(id: "unseen"))
        try await notices.waitForPost()

        await watch.announce()
        #expect(notices.posted == ["unseen"])
    }

    @Test func leavingWithNothingWaitingAnnouncesNothing() async {
        let notices = Notices()
        let watch = notices.buildWatch()
        watch.handleAskChange(nil)

        await watch.announce()
        #expect(notices.posted.isEmpty)
    }
}
