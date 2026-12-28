import ReceptorCore
import ReceptorProtocol
import Testing
@testable import Receptor

@MainActor
struct NotifPostTests {
    private static let line = "receptor notif post --text 'Locker 14' --json"

    @Test func theRequestShowsTheMessageAndNothingIsPostedYet() async throws {
        let fixture = try RequestFixture()
        defer { fixture.delete() }

        let request = try await fixture.askToRun(Self.line)

        #expect(request.title == "Claude wants to post a notification")
        #expect(RequestRow.list(request, modeLabel: nil) == [
            .fact(label: "Message", value: "Locker 14"),
            .command(Self.line),
            .fact(label: "Uses", value: "Agent notifications"),
        ])
        #expect(fixture.notices.added.isEmpty)
    }

    @Test func anApprovedMessageIsQuietNamesTheAgentAndStaysOutOfActivity() async throws {
        let fixture = try RequestFixture()
        defer { fixture.delete() }

        let (_, reply) = try await fixture.run(Self.line) { true }

        #expect(reply.isError != true)
        let posted = try #require(fixture.notices.added.first)
        #expect(posted.title == "Agent Claude")
        #expect(posted.body == "Locker 14")
        #expect(posted.isQuiet)
        #expect(posted.waitSeconds == nil)
        #expect(fixture.listAuditDetails() == ["", "Claude: receptor notif post"])
        let titles = fixture.model.activity.map { ActivityLine.build($0, agentName: "Claude").title }
        #expect(titles == ["Posted a notification", "Allowed Claude to post a notification"])
    }

    @Test func aCarefulAgentPostsWithoutARequest() async throws {
        let fixture = try RequestFixture(mode: .careful)
        defer { fixture.delete() }

        let (request, reply) = try await fixture.run(Self.line) { false }

        #expect(request == nil)
        #expect(reply.isError != true)
        #expect(fixture.notices.added.map(\.body) == ["Locker 14"])
        #expect(fixture.listAuditDetails() == [""])
    }

    @Test(arguments: ["receptor notif post", "receptor notif post --text ' '", "receptor notif post --text a --text b"])
    func aMessageThatCannotBePostedIsRefusedWithoutAsking(line: String) async throws {
        let fixture = try RequestFixture()
        defer { fixture.delete() }

        let (request, reply) = try await fixture.run(line) { true }

        #expect(request == nil)
        #expect(reply.isError == true)
        #expect(fixture.notices.added.isEmpty)
    }

    @Test(arguments: [NoticePermission.refused, .notAsked])
    func withoutIosAccessNobodyIsAsked(permission: NoticePermission) async throws {
        let fixture = try RequestFixture()
        defer { fixture.delete() }
        fixture.notices.setPermission(permission)

        let (request, reply) = try await fixture.run(Self.line) { true }

        #expect(request == nil)
        #expect(reply.isError == true)
    }

    @Test func theFourthMessageInAMinuteIsRefusedWithoutAsking() async throws {
        let fixture = try RequestFixture()
        defer { fixture.delete() }
        for _ in 0..<AgentNoticeQuota.perAgent {
            _ = try await fixture.run(Self.line) { true }
        }

        let (request, reply) = try await fixture.run(Self.line) { true }

        #expect(request == nil)
        #expect(reply.isError == true)
        #expect(fixture.notices.added.count == AgentNoticeQuota.perAgent)
    }

    @Test func aMessageIOSDidNotPostIsAFailureAndDoesNotCount() async throws {
        let fixture = try RequestFixture()
        defer { fixture.delete() }
        fixture.notices.setAddFailing(true)
        for _ in 0..<AgentNoticeQuota.perAgent {
            let (_, reply) = try await fixture.run(Self.line) { true }
            #expect(reply.isError == true)
        }
        fixture.notices.setAddFailing(false)

        let (_, reply) = try await fixture.run(Self.line) { true }

        #expect(reply.isError != true)
    }

    @Test func iosAccessIsReadAgainEachTime() async {
        let centre = FakeNoticeCentre()
        let source = NoticeAccessSource(centre: centre)
        #expect(source.findAccess() == .notAsked)

        await source.refresh()
        #expect(source.findAccess() == .granted)

        centre.setPermission(.refused)
        await source.refresh()
        #expect(source.findAccess() == .denied)
    }
}
