import Foundation
import Testing
@testable import ReceptorCore

@Suite("Activity item words") struct ActivityTextTests {
    private static let nowMs: Int64 = 1_798_335_600_000
    private static let hourMs: Int64 = 3_600_000
    private let time = ItemTimeText(zone: .gmt, locale: Locale(identifier: "en_GB"))
    private let fixture = FileLinkFixture()

    private func build(_ link: ActivityLink, isLive: Bool = true, nowMs: Int64 = nowMs) -> ActivityLinkText {
        .build(link, state: .find(link, isLive: isLive, nowMs: nowMs), nowMs: nowMs, time: time)
    }

    private func buildLink(
        direction: ActivityLink.Direction = .download,
        isOnce: Bool = false,
        device: String? = nil,
        end: FileLinkEnd? = nil
    ) -> ActivityLink {
        ActivityLink(
            id: "abcdefgh", connectionId: "c1", direction: direction, expiresAtMs: Self.nowMs + Self.hourMs,
            isOnce: isOnce, device: device, end: end
        )
    }

    private func listLines(_ text: ActivityLinkText) -> [String] {
        text.rows.map { "\($0.label): \($0.value)" }
    }

    @Test("A working link says how long it works and how often")
    func working() {
        #expect(listLines(build(buildLink())) == ["Works until: Today, 02:40", "Downloads: Any number"])
        #expect(listLines(build(buildLink(isOnce: true))).last == "Downloads: Once, not used yet")
        #expect(listLines(build(buildLink(direction: .upload, isOnce: true))).last == "Uploads: Once, not used yet")
        #expect(listLines(build(buildLink(device: "kitchen-pad"))).last == "Only for: kitchen-pad")
        #expect(build(buildLink()).endNote == nil)
    }

    @Test("A link that ended says how, and shows no rows", arguments: [
        (FileLinkEndCause.used, "Used today at 01:40"),
        (.owner, "Ended by you today at 01:40"),
        (.agent, "Ended today at 01:40"),
        (.access, "Ended today at 01:40"),
    ])
    func ended(cause: FileLinkEndCause, note: String) {
        let text = build(buildLink(end: FileLinkEnd(cause: cause, atMs: Self.nowMs)), isLive: false)
        #expect(text == ActivityLinkText(rows: [], endNote: note))
    }

    @Test("A link past its time has expired, and one that is gone has ended")
    func gone() {
        #expect(build(buildLink(), nowMs: Self.nowMs + Self.hourMs).endNote == "Expired today at 02:40")
        #expect(build(buildLink(), nowMs: Self.nowMs + 25 * Self.hourMs).endNote == "Expired yesterday at 02:40")
        #expect(build(buildLink(), nowMs: Self.nowMs + 49 * Self.hourMs).endNote == "Expired on Sun, 27 Dec 2026 at 02:40")
        #expect(build(buildLink(), isLive: false).endNote == "Ended")
    }

    @Test("A file's place is named the way the owner knows it", arguments: [
        ("out/cam-1.jpg", "cam-1.jpg", "Claude’s folder"),
        ("out/inbox/a.pdf", "a.pdf", "Claude’s folder"),
        ("files/a.txt", "a.txt", "Receptor’s folder"),
        ("shared/Documents/2027/Lease.pdf", "Lease.pdf", "Documents"),
        ("shared/Lease.pdf", "Lease.pdf", nil),
    ] as [(String, String, String?)])
    func places(path: String, name: String, folder: String?) {
        #expect(ActivityFilePlace.build(path: path, agentName: "Claude") == ActivityFilePlace(name: name, folder: folder))
    }
}

struct FileVersionTests {
    private let recorded = FileVersion(sizeBytes: 5, modifiedMs: 7)

    @Test func aFileHasChangedWhenItsSizeOrTimeDiffers() {
        #expect(!FileVersion(sizeBytes: 5, modifiedMs: 7).hasChanged(since: recorded))
        #expect(FileVersion(sizeBytes: 6, modifiedMs: 7).hasChanged(since: recorded))
        #expect(FileVersion(sizeBytes: 5, modifiedMs: 8).hasChanged(since: recorded))
    }

    @Test func onlyTheSizeCountsWhenNoTimeWasRecorded() {
        let untimed = FileVersion(sizeBytes: 5, modifiedMs: nil)

        #expect(!FileVersion(sizeBytes: 5, modifiedMs: 8).hasChanged(since: untimed))
        #expect(FileVersion(sizeBytes: 6, modifiedMs: 8).hasChanged(since: untimed))
    }
}
