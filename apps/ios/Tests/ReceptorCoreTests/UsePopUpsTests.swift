import Foundation
import ReceptorProtocol
import Testing
@testable import ReceptorCore

struct UsePopUpsTests {
    private static let nowMs: Int64 = 50_000_000
    private static let quietMs: Int64 = 600_000

    private func use(
        _ popUps: inout UsePopUps, _ use: AgentUse = .view(.calendar, connectionId: "a"), canShow: Bool = true, atMs: Int64 = nowMs
    ) -> Bool {
        let (next, shouldPopUp) = popUps.adding(use, canShow: canShow, atMs: atMs)
        popUps = next
        return shouldPopUp
    }

    private func build(_ line: String) throws -> AgentUse? {
        AgentUse.command(try IosCommandCall.parse(argv: line.split(separator: " ").map(String.init)), connectionId: "a")
    }

    @Test func oneConversationPopsUpOnce() {
        var popUps = UsePopUps.empty
        #expect(use(&popUps))
        #expect(!use(&popUps, .view(.photos, connectionId: "a"), atMs: Self.nowMs + 1))
        #expect(!use(&popUps, atMs: Self.nowMs + Self.quietMs))
    }

    @Test func tenQuietMinutesStartANewConversation() {
        var popUps = UsePopUps.empty
        #expect(use(&popUps))
        #expect(use(&popUps, atMs: Self.nowMs + Self.quietMs))
    }

    @Test func anyCallKeepsTheConversationGoing() {
        var popUps = UsePopUps.empty
        #expect(use(&popUps))
        #expect(!use(&popUps, .call(connectionId: "a"), atMs: Self.nowMs + Self.quietMs - 1))
        #expect(!use(&popUps, atMs: Self.nowMs + 2 * Self.quietMs - 2))
    }

    @Test func eachAppHasItsOwnConversation() {
        var popUps = UsePopUps.empty
        #expect(use(&popUps))
        #expect(use(&popUps, .view(.calendar, connectionId: "b")))
        #expect(!use(&popUps))
    }

    @Test func aPopUpThatCouldNotShowWaitsForTheNextUse() {
        var popUps = UsePopUps.empty
        #expect(!use(&popUps, canShow: false))
        #expect(use(&popUps, atMs: Self.nowMs + 1))
    }

    @Test func aCallThatUsesNoAbilityNeverPopsUp() {
        var popUps = UsePopUps.empty
        #expect(!use(&popUps, .call(connectionId: "a")))
        #expect(use(&popUps))
    }

    @Test func aFinishedConversationIsForgotten() {
        var popUps = UsePopUps.empty
        _ = use(&popUps)
        _ = use(&popUps, .call(connectionId: "b"), atMs: Self.nowMs + Self.quietMs)
        #expect(Array(popUps.conversations.keys) == ["b"])
    }

    @Test func aClockSetBackStartsANewConversation() {
        var popUps = UsePopUps.empty
        _ = use(&popUps)
        #expect(use(&popUps, atMs: Self.nowMs - 1))
    }

    @Test func aRestartKeepsTheConversation() throws {
        var popUps = UsePopUps.empty
        _ = use(&popUps)
        var stored = try VersionedFile.parse(try VersionedFile.build(popUps), as: UsePopUps.self)
        #expect(stored == popUps)
        #expect(!use(&stored, atMs: Self.nowMs + 1))
    }

    @Test func aFileFromBeforeKeepsItsConversationsAndPopsUpEvenIfItWasTurnedOff() throws {
        var popUps = try VersionedFile.parse(VectorFiles.loadData("use-pop-ups-v1.json"), as: UsePopUps.self)
        #expect(popUps.conversations.keys.sorted() == ["quiet", "told"])
        #expect(!use(&popUps, .view(.calendar, connectionId: "told"), atMs: Self.nowMs + 1))
        #expect(use(&popUps, .view(.calendar, connectionId: "quiet"), atMs: Self.nowMs + 1))
    }

    @Test func theStoredShapeHoldsOnlyTheConnectionAndItsTimes() throws {
        var popUps = UsePopUps.empty
        _ = use(&popUps)
        let text = String(decoding: try VersionedFile.build(popUps), as: UTF8.self)
        #expect(text == #"{"content":{"conversations":{"a":{"hasPoppedUp":true,"lastUsedAtMs":50000000}}},"version":2}"#)
    }

    @Test func aRequestForAFileNeverPopsUpBecauseItsNoticeAlreadyTellsTheOwner() throws {
        #expect(try build("calendar list") == .view(.calendar, connectionId: "a"))
        #expect(try build("files request plan") == AgentUse(connectionId: "a", ability: .files, canPopUp: false))
        #expect(try build("status") == nil)
    }
}
