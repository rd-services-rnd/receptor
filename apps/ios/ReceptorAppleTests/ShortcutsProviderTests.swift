import Foundation
import ReceptorCore
import Testing
@testable import Receptor

struct FixedShortcutList: ShortcutList {
    let shortcuts: [OwnerShortcut]

    func list() -> [OwnerShortcut] {
        shortcuts
    }
}

final class FakeShortcutOpener: ShortcutOpener, @unchecked Sendable {
    let handoff: ShortcutHandoff
    private(set) var opened: [URL] = []

    init(handoff: ShortcutHandoff) {
        self.handoff = handoff
    }

    func openIfForeground(_ url: URL) async -> ShortcutHandoff {
        opened.append(url)
        return handoff
    }
}

struct ShortcutsProviderTests {
    private let list = FixedShortcutList(shortcuts: [
        OwnerShortcut(name: "Lights off", agentIds: ["c1"]),
        OwnerShortcut(name: "Text Mum", agentIds: ["c2"]),
    ])

    private func build(_ opener: FakeShortcutOpener) -> ShortcutsProvider {
        ShortcutsProvider(shortcuts: list, opener: opener, environment: CapabilityFixture.buildEnvironment())
    }

    @Test func listShowsOnlyShortcutsSharedWithTheCaller() async throws {
        let outcome = try await CapabilityFixture.run(build(FakeShortcutOpener(handoff: .opened)), "shortcuts list")

        #expect(outcome == .ok("name\nLights off\n"))
    }

    @Test func runHandsOffAndNeverClaimsAResult() async throws {
        let opener = FakeShortcutOpener(handoff: .opened)

        let outcome = try await CapabilityFixture.run(build(opener), ["shortcuts", "run", "Lights off", "--input", "a&b c+d"])

        #expect(opener.opened.map(\.absoluteString) == ["shortcuts://run-shortcut?name=Lights%20off&input=text&text=a%26b%20c%2Bd"])
        #expect(outcome == .ok("shortcut: Lights off\nhandoff: opened in Shortcuts\nresult: not reported\n"))
    }

    @Test func aShortcutSharedWithAnotherAgentIsNotFound() async throws {
        let opener = FakeShortcutOpener(handoff: .opened)

        let outcome = try await CapabilityFixture.run(build(opener), ["shortcuts", "run", "Text Mum"])

        #expect(outcome.output.hasPrefix("receptor: not-found: the owner hasn't shared a shortcut named Text Mum."))
        #expect(opener.opened.isEmpty)
    }

    @Test func runningNeedsReceptorOnScreen() async throws {
        let outcome = try await CapabilityFixture.run(build(FakeShortcutOpener(handoff: .notForeground)), ["shortcuts", "run", "Lights off"])

        #expect(outcome.exitCode == .unavailable)
        #expect(outcome.output.hasPrefix("receptor: unavailable: Receptor isn't on screen, so it can't open Shortcuts."))
    }
}
