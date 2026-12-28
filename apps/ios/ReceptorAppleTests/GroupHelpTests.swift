import ReceptorCore
import ReceptorProtocol
import Testing
@testable import Receptor

@MainActor
struct GroupHelpTests {
    @Test(arguments: ["", " --help", " -h"])
    func aGroupsHelpIsANormalAnswer(ending: String) async throws {
        let fixture = try RequestFixture()
        defer { fixture.delete() }
        let answered = try await fixture.run("receptor photos\(ending)") { true }
        #expect(answered.request == nil)
        #expect(!answered.reply.isError)
        #expect(answered.reply.structured?.objectValue?["exit_code"] == .int(Int64(ExitCode.ok.rawValue)))
        #expect(answered.reply.structured?.objectValue?["output"] == .string(IosCommandHelp.buildGroupHelp("photos")))
    }

    @Test func anUnknownWordInAGroupIsStillAUsageError() async throws {
        let fixture = try RequestFixture()
        defer { fixture.delete() }
        let answered = try await fixture.run("receptor photos wipe") { true }
        #expect(answered.reply.structured?.objectValue?["exit_code"] == .int(Int64(ExitCode.usage.rawValue)))
    }
}
