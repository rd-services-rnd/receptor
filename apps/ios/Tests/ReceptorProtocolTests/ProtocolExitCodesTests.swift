import Foundation
import Testing
@testable import ReceptorProtocol

@Suite("Protocol exit codes")
struct ProtocolExitCodesTests {
    @Test("Exit codes match exit-codes.json names and numbers")
    func exitCodesMatchProtocolFile() throws {
        let pinned = try ProtocolFiles.decode([String: Int].self, from: "exit-codes.json")
        #expect(Set(ExitCode.allCases.map(\.protocolName)) == Set(pinned.keys))
        for (name, number) in pinned {
            let code = try #require(ExitCode.find(protocolName: name))
            #expect(code.rawValue == number)
            #expect(ExitCode(rawValue: number) == code)
        }
        for code in ExitCode.allCases {
            #expect(pinned[code.protocolName] == code.rawValue)
            let encoded = try JSONEncoder().encode(code)
            let decoded = try JSONDecoder().decode(ExitCode.self, from: encoded)
            #expect(decoded == code)
        }
        #expect(ExitCode.find(protocolName: "") == nil)
    }
}
