import Foundation
import Testing
import UIKit
@testable import Receptor

@MainActor
struct SystemShortcutOpenerTests {
    private final class Opened {
        var urls: [URL] = []
    }

    private struct Attempt: Equatable {
        let handoff: ShortcutHandoff
        let openedCount: Int
    }

    private func open(_ states: [UIApplication.State], opens: Bool = true) async throws -> Attempt {
        let opened = Opened()
        let opener = SystemShortcutOpener(activity: AppActivityFixture.build(states)) { url in
            opened.urls.append(url)
            return opens
        }
        let handoff = await opener.openIfForeground(try #require(URL(string: ShortcutsProvider.runBase)))
        return Attempt(handoff: handoff, openedCount: opened.urls.count)
    }

    @Test func aShortcutApprovedWithFaceIdOpensOnceTheAppIsActive() async throws {
        #expect(try await open([.inactive, .inactive, .active]) == Attempt(handoff: .opened, openedCount: 1))
        #expect(try await open([.inactive, .active], opens: false) == Attempt(handoff: .refused, openedCount: 1))
    }

    @Test func aShortcutDoesNotOpenFromTheBackground() async throws {
        #expect(try await open([.background]) == Attempt(handoff: .notForeground, openedCount: 0))
        #expect(try await open([.inactive, .background]) == Attempt(handoff: .notForeground, openedCount: 0))
    }
}
