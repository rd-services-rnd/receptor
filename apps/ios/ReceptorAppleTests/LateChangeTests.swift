import Foundation
import ReceptorCore
import ReceptorProtocol
import Testing
@testable import Receptor

@MainActor
struct LateChangeTests {
    nonisolated private static let add = "receptor calendar add --title Dentist --start 2026-07-03T09:00 --end 2026-07-03T10:00"
    nonisolated private static let asking = [
        add,
        "receptor calendar edit E1 --title Lunch",
        "receptor calendar delete E1",
        "receptor contacts add --given Kate",
        "receptor reminders add --title Milk",
        "receptor health write weight --kg 82.4 --id w1",
        "receptor files share photos/p1",
    ]

    @MainActor
    private struct Late {
        let clock: MovingClock
        let picture: TemporaryFolder
        let fixture: RequestFixture

        func delete() {
            fixture.delete()
            picture.delete()
        }
    }

    private func build(accessAnsweredAfterMs: Int64?) throws -> Late {
        let clock = MovingClock(startMs: SharedFilesFixture.nowMs)
        let picture = try TemporaryFolder()
        let url = picture.root.appending(path: "IMG_0001.HEIC")
        try Data("photo".utf8).write(to: url)
        let access = accessAnsweredAfterMs.map { waitMs in
            FakeAccess(.notAsked, afterAsk: .granted) { clock.advance(ms: waitMs) }
        }
        let fixture = try RequestFixture(
            events: [CalendarProviderTests.dinner],
            photo: .ready(url),
            access: access ?? FakeAccess(.granted),
            clock: clock
        )
        return Late(clock: clock, picture: picture, fixture: fixture)
    }

    private func getOutput(_ reply: ToolResult) throws -> String {
        try #require(reply.structured?.objectValue?["output"]?.stringValue)
    }

    private func expectNothingDone(_ late: Late) {
        #expect(late.fixture.calendar.stored.writeCount == 0)
        #expect(late.fixture.health.saveCount == 0)
        #expect(late.fixture.sharing.links.listLive().isEmpty)
    }

    @Test(arguments: asking, [Int64(35_001), 54_000])
    func accessAnsweredTooLateToAskIsRefusedWithAHint(line: String, waitMs: Int64) async throws {
        let late = try build(accessAnsweredAfterMs: waitMs)
        defer { late.delete() }

        let (request, reply) = try await late.fixture.run(line) { true }

        #expect(request == nil)
        #expect(reply.isError)
        let output = try getOutput(reply)
        #expect(output.hasPrefix("receptor: no-answer: "))
        #expect(output.contains("Nothing was done."))
        #expect(output.contains("If iOS asked about access, that is answered now. Send the call again."))
        expectNothingDone(late)
    }

    @Test(arguments: asking)
    func accessAnsweredAfterTheCallIsOverIsRefused(line: String) async throws {
        let late = try build(accessAnsweredAfterMs: 70_000)
        defer { late.delete() }

        let (request, reply) = try await late.fixture.run(line) { true }

        #expect(request == nil)
        #expect(try getOutput(reply).hasPrefix("receptor: no-answer: "))
        expectNothingDone(late)
    }

    @Test(arguments: asking)
    func theRequestShowsOnlyTheTimeThatIsLeft(line: String) async throws {
        let late = try build(accessAnsweredAfterMs: 30_000)
        defer { late.delete() }

        let (shown, _) = try await late.fixture.run(line) { false }

        let request = try #require(shown)
        #expect(request.expiresAtMs == SharedFilesFixture.nowMs + 55_000)
        let now = Date(timeIntervalSince1970: Double(late.clock.nowMs()) / 1_000)
        #expect(RequestHeader.remainingSeconds(request, at: now) == 25)
        #expect(RequestHeader.fraction(25) == 25.0 / 55.0)
        #expect(RequestHeader.fraction(55) == 1)
    }

    @Test func aChangeApprovedInTimeIsStillMade() async throws {
        let late = try build(accessAnsweredAfterMs: 35_000)
        defer { late.delete() }

        let (request, reply) = try await late.fixture.run(Self.add) {
            late.clock.advance(ms: 19_000)
            return true
        }

        #expect(request != nil)
        #expect(!reply.isError)
        #expect(late.fixture.calendar.stored.item?.title == "Dentist")
        #expect(late.fixture.calendar.stored.writeCount == 1)
    }

    @Test(arguments: asking)
    func anApprovalAfterTheDeadlineDoesNothing(line: String) async throws {
        let late = try build(accessAnsweredAfterMs: nil)
        defer { late.delete() }

        let (request, reply) = try await late.fixture.run(line, expecting: .notProven(.failed)) {
            late.clock.advance(ms: 55_000)
            return true
        }

        #expect(request != nil)
        #expect(try getOutput(reply).hasPrefix("receptor: no-answer: "))
        expectNothingDone(late)
    }

    @Test func aViewHasTheSameDeadline() async throws {
        let late = try build(accessAnsweredAfterMs: nil)
        defer { late.delete() }
        try late.fixture.sharing.fixture.write("plan", at: "files/plan.txt")

        let request = try await late.fixture.askToView("files/plan.txt")

        #expect(request.expiresAtMs == SharedFilesFixture.nowMs + 55_000)
    }
}
