import Foundation
import ReceptorCore
import Testing
@testable import Receptor

@MainActor
struct UsePopUpModelTests {
    private final class Phone {
        var isUnlocked = true
        var isAsking = false
    }

    private let phone = Phone()
    private let use = AgentUse.view(.calendar, connectionId: "a")

    private func build(_ temporary: TemporaryFolder, nowMs: Int64 = 1_000_000) -> UsePopUpModel {
        UsePopUpModel(
            folder: temporary.folder, clock: FixedClock(nowValueMs: nowMs),
            isUnlocked: { [phone] in phone.isUnlocked }, isAsking: { [phone] in phone.isAsking }
        )
    }

    @Test func popUpsAreOnUntilTheOwnerTurnsThemOffAndTheChoiceIsKept() throws {
        let temporary = try TemporaryFolder()
        defer { temporary.delete() }
        let model = build(temporary)
        #expect(model.isOn)
        model.turn(isOn: false)
        #expect(!model.isOn)
        let restarted = build(temporary)
        #expect(!restarted.isOn)
        #expect(!restarted.claim(use, isCardShown: true))
    }

    @Test func aRestartInTheSameConversationDoesNotPopUpAgain() throws {
        let temporary = try TemporaryFolder()
        defer { temporary.delete() }
        #expect(build(temporary).claim(use, isCardShown: true))
        #expect(!build(temporary, nowMs: 1_500_000).claim(use, isCardShown: true))
        #expect(build(temporary, nowMs: 2_100_000).claim(use, isCardShown: true))
    }

    @Test func aLockedPhoneStaysDarkAndTheNextUseAfterUnlockingPopsUp() throws {
        let temporary = try TemporaryFolder()
        defer { temporary.delete() }
        let model = build(temporary)
        phone.isUnlocked = false
        #expect(!model.claim(use, isCardShown: true))
        phone.isUnlocked = true
        #expect(model.claim(use, isCardShown: true))
        #expect(!model.claim(use, isCardShown: true))
    }

    @Test func nothingPopsUpWhileTheOwnerIsAskedToApprove() throws {
        let temporary = try TemporaryFolder()
        defer { temporary.delete() }
        let model = build(temporary)
        phone.isAsking = true
        #expect(!model.claim(use, isCardShown: true))
        phone.isAsking = false
        #expect(model.claim(use, isCardShown: true))
    }

    @Test func withNoCardThereIsNothingToPopUp() throws {
        let temporary = try TemporaryFolder()
        defer { temporary.delete() }
        let model = build(temporary)
        #expect(!model.claim(use, isCardShown: false))
        #expect(model.claim(use, isCardShown: true))
    }
}
