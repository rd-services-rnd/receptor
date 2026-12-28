import Foundation
import Testing
@testable import ReceptorCore

@Suite("Shared health types") struct ProtocolHealthTypesTests {
    private struct Document: Decodable {
        let types: [PinnedType]
    }

    private struct PinnedType: Decodable {
        let name: String
        let platforms: [String]
        let dailyUnit: String?
    }

    @Test("Health types and their daily units match the shared list")
    func types() throws {
        let file = IosCommandRegistryTests.commandsJson.deletingLastPathComponent().appendingPathComponent("health-types.json")
        let pinned = try JSONDecoder().decode(Document.self, from: Data(contentsOf: file)).types.filter { $0.platforms.contains("ios") }
        #expect(Set(pinned.map(\.name)) == Set(HealthType.allCases.map(\.key)))
        for type in HealthType.allCases {
            #expect(pinned.first { $0.name == type.key }?.dailyUnit == type.dailyUnit, "\(type.key)")
        }
    }
}
