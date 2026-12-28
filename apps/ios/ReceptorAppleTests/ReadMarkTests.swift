import Foundation
import ReceptorCore
import Testing
@testable import Receptor

@MainActor
struct ReadMarkTests {
    @Test func aFileTheOwnerLetsAnAgentSeeCountsAsARead() async throws {
        let fixture = try RequestFixture()
        defer { fixture.delete() }
        try fixture.sharing.fixture.write("Dear Sam", at: "files/letter.txt")

        let declined = try await fixture.view("files/letter.txt") { false }
        #expect(declined.reply.isError)
        #expect(fixture.sessions.countLocalReads(connectionId: "c1") == 0)

        let shown = try await fixture.view("files/letter.txt") { true }
        #expect(!shown.reply.isError)
        #expect(fixture.sessions.countLocalReads(connectionId: "c1") == 1)
    }

    @Test func anEventTheOwnerApprovesIsEchoedBackAndCountsAsARead() async throws {
        let fixture = try RequestFixture()
        defer { fixture.delete() }
        let line = "receptor calendar add --title Dentist --start 2026-07-03T09:00 --end 2026-07-03T10:00"

        let added = try await fixture.run(line) { true }

        #expect(!added.reply.isError)
        #expect(fixture.sessions.countLocalReads(connectionId: "c1") == 1)
    }
}
