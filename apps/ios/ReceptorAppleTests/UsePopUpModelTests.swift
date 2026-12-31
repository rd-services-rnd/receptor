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

    @Test func anUpdateFromTurnedOffPopsUpOncePerConversationAndDropsTheOldChoice() throws {
        let temporary = try TemporaryFolder()
        defer { temporary.delete() }
        let file = temporary.folder.fileUrl(.usePopUps)
        try Data(#"{"content":{"conversations":{"a":{"hasPoppedUp":false,"lastUsedAtMs":900000}},"isOn":false},"version":1}"#.utf8).write(to: file)
        #expect(build(temporary).claim(use, hasPlace: true))
        #expect(!build(temporary, nowMs: 1_500_000).claim(use, hasPlace: true))
        let stored = String(decoding: try Data(contentsOf: file), as: UTF8.self)
        #expect(stored == #"{"content":{"conversations":{"a":{"hasPoppedUp":true,"lastUsedAtMs":1500000}}},"version":2}"#)
        #expect(!FileManager.default.fileExists(atPath: temporary.folder.fileUrl(.usePopUpsUnreadable).path(percentEncoded: false)))
    }

    @Test func aRestartInTheSameConversationDoesNotPopUpAgain() throws {
        let temporary = try TemporaryFolder()
        defer { temporary.delete() }
        #expect(build(temporary).claim(use, hasPlace: true))
        #expect(!build(temporary, nowMs: 1_500_000).claim(use, hasPlace: true))
        #expect(build(temporary, nowMs: 2_100_000).claim(use, hasPlace: true))
    }

    @Test func aLockedPhoneStaysDarkAndTheNextUseAfterUnlockingPopsUp() throws {
        let temporary = try TemporaryFolder()
        defer { temporary.delete() }
        let model = build(temporary)
        phone.isUnlocked = false
        #expect(!model.claim(use, hasPlace: true))
        phone.isUnlocked = true
        #expect(model.claim(use, hasPlace: true))
        #expect(!model.claim(use, hasPlace: true))
    }

    @Test func nothingPopsUpWhileTheOwnerIsAskedToApprove() throws {
        let temporary = try TemporaryFolder()
        defer { temporary.delete() }
        let model = build(temporary)
        phone.isAsking = true
        #expect(!model.claim(use, hasPlace: true))
        phone.isAsking = false
        #expect(model.claim(use, hasPlace: true))
    }

    @Test func withNoCardAndNoNoticeThereIsNothingToPopUp() throws {
        let temporary = try TemporaryFolder()
        defer { temporary.delete() }
        let model = build(temporary)
        #expect(!model.claim(use, hasPlace: false))
        #expect(model.claim(use, hasPlace: true))
    }
}
