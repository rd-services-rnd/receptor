import ReceptorCore
import Testing
import UIKit
@testable import Receptor

@MainActor
struct CameraLensTests {
    private final class Finder: CameraViewfinder {
        var showsFrames = true
        var updates = 0

        func updateRotation() {
            updates += 1
        }
    }

    @Test func eachInputRefreshesRotationWithoutChangingTheOriginalIdleSetting() async throws {
        let initial = UIApplication.shared.isIdleTimerDisabled
        let preview = CameraFixture().preview
        defer { preview.cancel() }
        let finder = Finder()
        preview.viewfinder = finder
        for (index, lens) in [CameraLens.back, .front, .front].enumerated() {
            let ticket = try #require(preview.reserve("c1"))
            try await preview.open(CameraShot(id: String(index), agentName: "Claude", lens: lens), for: ticket)
            #expect(UIApplication.shared.isIdleTimerDisabled)
            #expect(finder.updates == min(index + 1, 2))
            #expect(preview.record(ticket, path: "out/photo.jpg", photo: .init(sizeBytes: 0, digest: Data())))
            await preview.finish(ticket)
        }
        preview.cancel()
        #expect(UIApplication.shared.isIdleTimerDisabled == initial)
    }

    @Test func failedCameraStartAfterOpeningRestoresTheIdleTimer() async throws {
        let initial = UIApplication.shared.isIdleTimerDisabled
        let fixture = CameraFixture()
        fixture.camera.failsToStart.withLock { $0 = true }
        let preview = fixture.preview
        let ticket = try #require(preview.reserve("c1"))
        await #expect(throws: CameraStop.unavailable) {
            try await preview.open(CameraShot(id: "one", agentName: "Claude", lens: .back), for: ticket)
        }
        #expect(UIApplication.shared.isIdleTimerDisabled)
        await preview.finish(ticket)
        #expect(UIApplication.shared.isIdleTimerDisabled == initial)
    }

    @Test func failedOpeningRestoresTheIdleTimer() async throws {
        let initial = UIApplication.shared.isIdleTimerDisabled
        let camera = FakePhotoCamera()
        let preview = CameraPreview(camera: camera, activity: AppActivity(readState: { .active }), openWindow: { _ in nil })
        let ticket = try #require(preview.reserve("c1"))
        await #expect(throws: CameraStop.leftApp) {
            try await preview.open(CameraShot(id: "one", agentName: "Claude", lens: .back), for: ticket)
        }
        await preview.finish(ticket)
        #expect(UIApplication.shared.isIdleTimerDisabled == initial)
        #expect(await !camera.isRunning())
    }
}
