import Foundation
import ReceptorCore
import Testing
@testable import Receptor

@MainActor
struct CameraSaveTests {
    enum Exit: CaseIterable {
        case cancel, deadline, lateReplacement, success
    }

    @Test(arguments: Exit.allCases, [false, true])
    func onlyALivePhotoReplacesTheOutput(_ exit: Exit, existing: Bool) async throws {
        let folder = try TemporaryFolder()
        defer { folder.delete() }
        let files = AppFileRoots(urls: [.out: folder.root])
        let path = "out/photo.jpg"
        let destination = folder.root.appending(path: "photo.jpg")
        let old = Data([1])
        if existing { _ = try files.write(old, to: path) }
        let preview = CameraFixture().preview
        defer { preview.cancel() }
        let ticket = try #require(preview.reserve("c1"))
        try await preview.open(CameraShot(id: "one", agentName: "Claude", lens: .back), for: ticket)
        let bytes = Data([2])
        let staged = try files.stagePhoto(bytes, to: path)
        let temporary = try #require(staged.temporary)
        #expect(try Data(contentsOf: temporary) == bytes)
        let deadline = CallDeadline(arrivedAtMs: 0)
        let clock: any ReceptorCore.Clock
        switch exit {
        case .cancel:
            preview.cancel()
            clock = FixedClock(nowValueMs: 0)
        case .deadline: clock = FixedClock(nowValueMs: deadline.endsAtMs)
        case .lateReplacement: clock = SteppingClock(startMs: deadline.endsAtMs - 2)
        case .success: clock = FixedClock(nowValueMs: 0)
        }
        let photo = CameraSession.Photo(sizeBytes: bytes.count, digest: Data())
        let saved = try preview.commit(staged, ticket: ticket, photo: photo, deadline: deadline, clock: clock)
        #expect(saved == (exit == .success))
        #expect(!FileManager.default.fileExists(atPath: temporary.path))
        #expect(preview.session.count == (saved ? 1 : 0))
        if saved || existing {
            #expect(try Data(contentsOf: destination) == (saved ? bytes : old))
        } else {
            #expect(!FileManager.default.fileExists(atPath: destination.path))
        }
    }
}
