import Foundation
import ReceptorCore
import Synchronization
import Testing
@testable import Receptor

private final class AskedLog: Sendable {
    private let words = Mutex<[String]>([])

    func append(_ text: String) {
        words.withLock { $0.append(text) }
    }

    var all: [String] {
        words.withLock { $0 }
    }
}

struct FilesRequestProviderTests {
    private func build(_ fixture: SharedFilesFixture, log: AskedLog) -> FilesRequestProvider {
        FilesRequestProvider(
            shared: fixture.shared,
            ids: SystemIds.build(),
            audit: fixture.audit,
            onAsked: { request, name in log.append("\(name): \(request.words.text)") },
            environment: fixture.environment
        )
    }

    @Test func askingTwiceForTheSameThingAsksTheOwnerOnce() async throws {
        let fixture = try SharedFilesFixture()
        defer { fixture.delete() }
        let log = AskedLog()
        let provider = build(fixture, log: log)

        let first = try await CapabilityFixture.run(provider, ["files", "request", "this year's invoices", "--json", "--fields", "state"])
        let second = try await CapabilityFixture.run(provider, ["files", "request", "this year's invoices", "--json", "--fields", "state"])
        let other = try await CapabilityFixture.run(provider, ["files", "request", "holiday photos"])

        #expect(first == .ok("{\"state\":\"waiting\"}\n"))
        #expect(second == first)
        #expect(other == .refused(OwnerRequestRefusals.buildBusy()))
        #expect(log.all == ["Claude: this year's invoices"])
        #expect(fixture.audit.recent(limit: 5).map { "\($0.actor) \($0.action) \($0.detail)" } == ["c1 files.request this year's invoices"])
    }

    @Test func aSharedAnswerNamesThePath() async throws {
        let fixture = try SharedFilesFixture()
        defer { fixture.delete() }
        try fixture.write("one", at: "picked/Invoices/a.txt")
        let provider = build(fixture, log: AskedLog())
        _ = try await CapabilityFixture.run(provider, ["files", "request", "invoices"])
        let request = try #require(fixture.shared.store.find().requests.first)
        let picked = try #require(fixture.shared.pick(fixture.getUrl("picked/Invoices")))
        _ = fixture.shared.store.change { state in
            (state.sharing(picked, id: "i1", forRequest: request, atMs: SharedFilesFixture.nowMs), ())
        }

        let outcome = try await CapabilityFixture.run(provider, ["files", "request", "invoices", "--json"])

        #expect(outcome.output.contains("\"state\":\"shared\""))
        #expect(outcome.output.contains("\"path\":\"shared/Invoices\""))
    }

    @Test func aDeclinedRequestIsRefusedWithoutAskingAgain() async throws {
        let fixture = try SharedFilesFixture()
        defer { fixture.delete() }
        let log = AskedLog()
        let provider = build(fixture, log: log)
        _ = try await CapabilityFixture.run(provider, ["files", "request", "invoices"])
        let request = try #require(fixture.shared.store.find().requests.first)
        _ = fixture.shared.store.change { state in
            (state.declining(requestId: request.id, atMs: SharedFilesFixture.nowMs), ())
        }

        let outcome = try await CapabilityFixture.run(provider, ["files", "request", "please, the invoices"])

        #expect(outcome == .refused(FileReachText.buildDeclined(ownerName: AppCommandRunner.ownerName)))
        #expect(log.all.count == 1)
    }
}
