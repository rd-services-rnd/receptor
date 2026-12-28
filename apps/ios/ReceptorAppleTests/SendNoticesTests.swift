import ReceptorCore
import Testing
import UIKit
@testable import Receptor

@MainActor
struct SendNoticesTests {
    private final class Posted {
        var notices: [FileNotice] = []
    }

    private let link = FileLink(
        token: String(repeating: "t", count: 32),
        connectionId: "c1",
        path: "files/film.mov",
        name: "film.mov",
        version: FileVersion(sizeBytes: 1, modifiedMs: 1),
        expiresAtMs: 1,
        isOnce: false
    )

    private func askTwice(_ states: [UIApplication.State]) async -> [FileNotice] {
        let posted = Posted()
        let notices = SendNotices(activity: AppActivityFixture.build(states)) { posted.notices.append($0) }
        await notices.askToKeepOpen(link)
        await notices.askToKeepOpen(link)
        return posted.notices
    }

    @Test func aDownloadStraightAfterFaceIdAsksForNothing() async {
        #expect(await askTwice([.inactive, .inactive, .active]).isEmpty)
    }

    @Test func aDownloadOffScreenAsksOnce() async {
        #expect(await askTwice([.background]) == [FileNotice.build(sending: link)])
    }
}
