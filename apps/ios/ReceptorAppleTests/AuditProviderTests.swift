import Foundation
import ReceptorCore
import Testing
@testable import Receptor

struct AuditProviderTests {
    private func buildAudit() -> AuditLog {
        let audit = AuditLog(store: InMemoryAuditStore(), clock: FixedClock(nowValueMs: CapabilityFixture.nowMs))
        audit.record(actor: "c1", action: "cmd", detail: "receptor contacts search Sam", outcome: "ok")
        audit.record(actor: "c2", action: "cmd", detail: "receptor loc fix", outcome: "ok")
        audit.record(actor: "c1", action: "view", detail: "out/a.jpg", outcome: "ok")
        return audit
    }

    @Test func listShowsOnlyTheCallersEntriesNewestFirst() async throws {
        let provider = AuditProvider(audit: buildAudit(), environment: CapabilityFixture.buildEnvironment())

        let outcome = try await CapabilityFixture.run(provider, "audit list --fields seq,action,detail")

        #expect(outcome == .ok("seq\taction\tdetail\n3\tview\tout/a.jpg\n1\tcmd\treceptor contacts search Sam\n"))
    }

    @Test func sinceASequenceNumberSkipsOlderEntries() async throws {
        let provider = AuditProvider(audit: buildAudit(), environment: CapabilityFixture.buildEnvironment())

        let outcome = try await CapabilityFixture.run(provider, "audit list --since 1 --json --fields seq")

        #expect(outcome == .ok("{\"seq\":3}\n"))
    }

    @Test func verifyReportsAnIntactChain() async throws {
        let provider = AuditProvider(audit: buildAudit(), environment: CapabilityFixture.buildEnvironment())

        let outcome = try await CapabilityFixture.run(provider, "audit verify")

        #expect(outcome == .ok("ok: true\nentries: 3\n"))
    }
}
