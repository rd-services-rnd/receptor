import Foundation
import Testing
@testable import ReceptorCore

struct CameraSessionTests {
    @Test func approvalIsExclusiveAndEachCallCanStartOnlyOnce() throws {
        var session = CameraSession()
        func reserve(_ id: String, at time: ContinuousClock.Instant) -> CameraSession.Ticket? {
            session.reserve(for: id, at: time)
        }
        func start(_ ticket: CameraSession.Ticket, at time: ContinuousClock.Instant) -> Bool {
            session.start(ticket, at: time)
        }
        let first = try #require(reserve("a", at: .now))
        #expect(first.needsApproval)
        #expect(reserve("a", at: .now) == nil)
        #expect(reserve("b", at: .now) == nil)
        #expect(start(first, at: .now))
        #expect(!start(first, at: .now))
        session.record(first, path: "one", photo: .init(sizeBytes: 1, digest: Data([1])), at: .now)
        #expect(reserve("b", at: .now) == nil)
        #expect(session.findPhoto(for: "b", path: "one", at: .now) == nil)
        #expect(session.findPhoto(for: "a", path: "one", at: .now)?.digest == Data([1]))
        let second = try #require(reserve("a", at: .now))
        #expect(!second.needsApproval)
        session.end()
        let third = try #require(reserve("a", at: .now))
        #expect(third.needsApproval)
        #expect(!start(second, at: .now))
        #expect(!start(first, at: .now))
        #expect(session.findPhoto(for: "a", path: "one", at: .now) == nil)
        #expect(start(third, at: .now))
        session.end()
        session.record(third, path: "late", photo: .init(sizeBytes: 0, digest: Data()), at: .now)
        #expect(session.count == 0)
    }

    @Test func fiveMinutesAreMeasuredFromTheLastPhoto() throws {
        var session = CameraSession()
        func reserve(_ id: String, at time: ContinuousClock.Instant) -> CameraSession.Ticket? {
            session.reserve(for: id, at: time)
        }
        func start(_ ticket: CameraSession.Ticket, at time: ContinuousClock.Instant) -> Bool {
            session.start(ticket, at: time)
        }
        let now = ContinuousClock.now
        let first = try #require(reserve("a", at: now))
        #expect(start(first, at: now))
        session.record(first, path: "one", photo: .init(sizeBytes: 0, digest: Data()), at: now + .seconds(5))
        #expect(!session.isExpired(at: now + .seconds(304)))
        #expect(session.isExpired(at: now + .seconds(305)))
        #expect(session.findPhoto(for: "a", path: "one", at: now + .seconds(305)) == nil)
    }

    @Test func noCountIsShownBeforeTheFirstPhoto() {
        #expect(CameraText.buildCount(0).isEmpty)
        #expect(CameraText.buildCount(1) == "1 photo taken")
        #expect(CameraText.buildCount(2) == "2 photos taken")
        #expect(CameraText.buildCountdown(secondsLeft: 3) == "Taking a photo in 3…")
    }
}
