import Foundation
import Testing
@testable import ReceptorProtocol

private struct PinnedRefusalEntry: Decodable {
    let exit: String
}

@Suite("Protocol refusal reasons")
struct ProtocolRefusalsTests {
    @Test("Refusal reasons match refusals.json keys and exit codes")
    func refusalReasonsMatchProtocolFile() throws {
        let exitNumbersByName = try ProtocolFiles.decode([String: Int].self, from: "exit-codes.json")
        let pinned = try ProtocolFiles.decode([String: PinnedRefusalEntry].self, from: "refusals.json")
        #expect(Set(RefusalReason.allCases.map(\.rawValue)) == Set(pinned.keys))
        for (key, entry) in pinned {
            let reason = try #require(RefusalReason.find(key))
            #expect(reason.key == key)
            #expect(reason.exitCode.protocolName == entry.exit)
            let expectedNumber = try #require(exitNumbersByName[entry.exit])
            #expect(reason.exitCode.rawValue == expectedNumber)
        }
        #expect(RefusalReason.find("") == nil)
    }
}
