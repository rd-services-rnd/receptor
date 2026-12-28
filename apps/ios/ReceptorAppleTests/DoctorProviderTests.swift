import ReceptorCore
import ReceptorProtocol
import Testing
import UIKit
@testable import Receptor

@MainActor
struct DoctorProviderTests {
    private static let device = DoctorDevice(model: "iPhone18,1", noun: "phone", system: "iOS", systemVersion: "26.2", receptorVersion: "1.2.0")

    private static func build(_ facts: ProblemFacts) -> DoctorFacts {
        DoctorProbe.build(facts, device: device, backgroundRefresh: .on, isLowPowerOn: false, notifications: .denied, canApprove: true)
    }

    private func run(_ line: String, facts: ProblemFacts) async throws -> CommandOutcome {
        let doctorFacts = Self.build(facts)
        let provider = DoctorProvider(readFacts: { doctorFacts }, environment: CapabilityFixture.buildEnvironment())
        return try await CapabilityFixture.run(provider, line)
    }

    @Test func textIsTheReportAndFieldsAndJsonAreOneRecord() async throws {
        let facts = ProblemFacts(link: .linked, signedOut: [], accessOff: [])

        let text = try await run("doctor", facts: facts)
        let some = try await run("doctor --json --fields model,problem", facts: facts)

        #expect(text.output.hasPrefix("Receptor doctor\nPhone: Apple iPhone18,1\n"))
        #expect(some == .ok("{\"model\":\"iPhone18,1\",\"problem\":1}\n"))
    }

    @Test func otherAgentsAreNeverNamed() async throws {
        let facts = ProblemFacts(link: .linked, signedOut: [NamedAgent(id: "c2", name: "Private agent")], accessOff: [.contacts])

        for line in ["doctor", "doctor --json"] {
            let outcome = try await run(line, facts: facts)
            #expect(outcome.output.contains("Contacts"))
            #expect(!outcome.output.contains("Private agent"))
        }
    }

    @Test func notificationsAreReportedOnce() {
        let facts = Self.build(ProblemFacts(link: .linked, signedOut: [], accessOff: [.agentNotifications, .photos]))

        #expect(facts.accessOff == [.photos])
        #expect(facts.notifications == .denied)
    }

    @Test func backgroundRefreshFollowsIos() {
        #expect(DoctorProbe.toBackgroundRefresh(.available) == .on)
        #expect(DoctorProbe.toBackgroundRefresh(.denied) == .off)
        #expect(DoctorProbe.toBackgroundRefresh(.restricted) == .restricted)
    }
}
