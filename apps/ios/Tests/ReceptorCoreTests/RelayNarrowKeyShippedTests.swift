import Foundation
import Testing
@testable import ReceptorCore

@Suite("Shipped relay narrowing key")
struct RelayNarrowKeyShippedTests {
    private static let propertyPrefix = "receptor.relayNarrowKey="

    private static func readAndroidKey() throws -> String {
        let repositoryRoot = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent()
            .deletingLastPathComponent()
            .deletingLastPathComponent()
            .deletingLastPathComponent()
            .deletingLastPathComponent()
        let properties = repositoryRoot
            .appendingPathComponent("apps")
            .appendingPathComponent("android")
            .appendingPathComponent("gradle.properties")
        let text = try String(contentsOf: properties, encoding: .utf8)
        let line = try #require(text.split(whereSeparator: \.isNewline).first { $0.hasPrefix(propertyPrefix) })
        return String(line.dropFirst(propertyPrefix.count)).trimmingCharacters(in: .whitespaces)
    }

    @Test("The shipped key is the one the Android build ships")
    func matchesAndroidBuild() throws {
        #expect(try Self.readAndroidKey() == RelayNarrowKey.shippedKeyBase64)
    }

    @Test("The shipped key parses to a built-in key")
    func shippedIsBuiltIn() {
        guard case .builtIn = RelayNarrowKey.shipped else {
            Issue.record("Shipped key is not built in")
            return
        }
    }
}
