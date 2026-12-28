import Foundation
import Testing
@testable import ReceptorProtocol

@Suite("Protocol agent modes")
struct ProtocolAgentModesTests {
    @Test("Modes, custom key, code, internet and status keys match agent-modes.json")
    func agentModesMatchProtocolFile() throws {
        let document = try ProtocolFiles.decode(AgentModesDocument.self, from: "agent-modes.json")
        #expect(AgentMode.allCases.map(\.rawValue) == document.modes)
        #expect(AgentModeChoice.customKey == document.custom)
        #expect(AgentModeChoice.custom.key == document.custom)
        #expect(AgentModeChoice.find(document.custom) == .custom)
        for mode in AgentMode.allCases {
            #expect(AgentMode.find(mode.rawValue) == mode)
            #expect(AgentModeChoice.find(mode.rawValue) == .named(mode))
            #expect(AgentModeChoice.named(mode).key == mode.rawValue)
            let encoded = try JSONEncoder().encode(AgentModeChoice.named(mode))
            let decoded = try JSONDecoder().decode(AgentModeChoice.self, from: encoded)
            #expect(decoded == .named(mode))
        }
        #expect(CodeAccess.allCases.map(\.rawValue) == document.code)
        #expect(InternetAccess.allCases.map(\.rawValue) == document.internet)

        let statusKeys = [
            AgentModeChoice.statusKey,
            CodeAccess.statusKey,
            InternetAccess.statusKey,
        ]
        #expect(Set(statusKeys) == Set(document.statusKeys.values))
        #expect(Set(statusKeys).count == document.statusKeys.count)
        for key in statusKeys {
            #expect(document.statusKeys[key] == key)
        }
    }

    @Test("Ordered access ladders preserve narrowing invariants")
    func accessLaddersOrderNarrowestToWidest() throws {
        let document = try ProtocolFiles.decode(AgentModesDocument.self, from: "agent-modes.json")
        let codes = try document.code.map { try #require(CodeAccess.find($0)) }
        for (index, code) in codes.enumerated() {
            #expect(code.runsCode == (index > 0))
            #expect(code.execMode == (index > 0 ? .shell : .receptor))
            for otherIndex in codes.indices {
                let other = codes[otherIndex]
                #expect(code.isNarrowerOrEqual(to: other) == (index <= otherIndex))
                let narrower = CodeAccess.narrowest(code, other)
                #expect(narrower == codes[min(index, otherIndex)])
            }
        }
        let internets = try document.internet.map { try #require(InternetAccess.find($0)) }
        for (index, internet) in internets.enumerated() {
            for otherIndex in internets.indices {
                let other = internets[otherIndex]
                #expect(internet.isNarrowerOrEqual(to: other) == (index <= otherIndex))
                #expect(internet.isLowerThan(other) == (index < otherIndex))
                #expect(InternetAccess.narrowest(internet, other) == internets[min(index, otherIndex)])
            }
        }
        let messagings = try ["always", "after_reading", "never"].map { try #require(MessagingAsking.find($0)) }
        for (index, messaging) in messagings.enumerated() {
            for otherIndex in messagings.indices {
                let other = messagings[otherIndex]
                #expect(messaging.isNarrowerOrEqual(to: other) == (index <= otherIndex))
                #expect(MessagingAsking.narrowest(messaging, other) == messagings[min(index, otherIndex)])
            }
        }
    }
}
