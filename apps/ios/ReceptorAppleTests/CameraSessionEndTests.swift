import AVFoundation
import ReceptorCore
import Testing
import UIKit
@testable import Receptor

@MainActor
struct CameraSessionEndTests {
    enum Ending: CaseIterable {
        case done, leaving, lostFocus, controlCentre, lock, pause, agentPause, disconnect, unshare, cameraOff
        case readOnly, signedOut, fault, interruption, hidden, stopped, idle
    }

    @Test(arguments: Ending.allCases, [false, true])
    func eachEndingClosesTheWindowAndRequiresAnotherApproval(_ ending: Ending, initiallyDisabled: Bool) async throws {
        let original = UIApplication.shared.isIdleTimerDisabled
        UIApplication.shared.isIdleTimerDisabled = initiallyDisabled
        defer { UIApplication.shared.isIdleTimerDisabled = original }
        let fixture = CameraFixture()
        let preview = fixture.preview
        let ticket = try #require(preview.reserve("c1"))
        try await preview.open(CameraShot(id: ticket.id.uuidString, agentName: "Claude", lens: .back), for: ticket)
        #expect(UIApplication.shared.isIdleTimerDisabled)
        #expect(preview.record(ticket, path: "out/photo.jpg", photo: .init(sizeBytes: 0, digest: Data())))
        await preview.finish(ticket)
        #expect(preview.reserve("c2") == nil)
        let centre = NotificationCenter.default
        func change(_ state: OwnerState) {
            preview.isAllowed = { state.allowsCameraSession(for: $0) }
            preview.checkAccess()
        }
        switch ending {
        case .done: preview.cancel()
        case .leaving: centre.post(name: UIApplication.didEnterBackgroundNotification, object: nil)
        case .lostFocus: centre.post(name: UIScene.willDeactivateNotification, object: nil)
        case .controlCentre: centre.post(name: UIApplication.willResignActiveNotification, object: nil)
        case .lock: centre.post(name: UIApplication.protectedDataWillBecomeUnavailableNotification, object: nil)
        case .pause: change(OwnerFixture.buildState(pause: .paused(atMs: 1)))
        case .agentPause: change(OwnerFixture.buildState(agentPause: .paused(atMs: 1)))
        case .disconnect: change(OwnerFixture.buildState(agentIds: []))
        case .unshare: change(OwnerFixture.buildState(agent: []))
        case .cameraOff: change(OwnerFixture.buildState(device: []))
        case .readOnly: change(OwnerFixture.buildState(mode: .readOnly))
        case .signedOut: preview.end(for: "c1")
        case .fault: centre.post(name: AVCaptureSession.runtimeErrorNotification, object: fixture.camera.feed.session)
        case .interruption: centre.post(name: AVCaptureSession.wasInterruptedNotification, object: fixture.camera.feed.session)
        case .idle:
            _ = await preview.findStop(at: .now + .seconds(300))
        case .hidden:
            fixture.camera.frames.withLock { $0 = false }
            _ = await preview.findStop()
        case .stopped:
            await fixture.camera.stop()
            try await Task.sleep(for: .milliseconds(500))
        }
        #expect(preview.shot == nil)
        #expect(UIApplication.shared.isIdleTimerDisabled == initiallyDisabled)
        #expect(preview.reserve("c1")?.needsApproval == true)
        await #expect(throws: CameraStop.cancelled) {
            try await preview.open(CameraShot(id: "late", agentName: "Claude", lens: .front), for: ticket)
        }
        preview.cancel()
    }

    @Test func aLateOrRepeatedTurnCannotOpenTheCamera() async throws {
        let fixture = CameraFixture()
        let preview = fixture.preview
        let ticket = try #require(preview.reserve("c1"))
        let turn = CameraTurn(preview: preview, ticket: ticket)
        let shot = CameraShot(id: "one", agentName: "Claude", lens: .back)
        try await turn.open(shot)
        await #expect(throws: CameraStop.cancelled) { try await turn.open(shot) }
        preview.cancel()
        await preview.finish(ticket)
        await #expect(throws: CameraStop.cancelled) { try await turn.open(shot) }
        #expect(preview.shot == nil)
        #expect(await !fixture.camera.isRunning())
    }

    @Test func aCountdownWaitsForVisibleFrames() async throws {
        let fixture = CameraFixture()
        let preview = fixture.preview
        let ticket = try #require(preview.reserve("c1"))
        fixture.camera.frames.withLock { $0 = false }
        let turn = CameraTurn(preview: preview, ticket: ticket)
        let shot = CameraShot(id: "one", agentName: "Claude", lens: .front)
        let running = Task {
            try await turn.open(shot)
            turn.show(secondsLeft: 3)
        }
        while !(await fixture.camera.isRunning()) { await Task.yield() }
        #expect(preview.secondsLeft == nil)
        fixture.camera.frames.withLock { $0 = true }
        try await running.value
        #expect(preview.secondsLeft == 3)
        preview.cancel()
        await preview.finish(ticket)
    }

    @Test func bothLensesAndViewingTheSameBytesShareOneApproval() async throws {
        let fixture = try RequestFixture()
        defer { fixture.delete() }
        let first = try await fixture.run("receptor cam photo --out out/a.jpg") { true }
        #expect(first.request != nil && first.reply.isError != true)
        let second = try await fixture.run("receptor cam photo --lens front") { false }
        #expect(second.request == nil && second.reply.isError != true)
        #expect(fixture.camera.preview.session.count == 2)
        #expect(fixture.listAuditDetails().count == 3)
        let files = fixture.sharing.fixture
        let path = "out/c1/a.jpg"
        try files.write("initial", at: path)
        let photo = try #require(fixture.camera.files.find("out/a.jpg"))
        try photo.write(to: files.getUrl(path))
        let view = try await fixture.view("out/a.jpg") { false }
        #expect(view.request == nil && view.reply.isError != true)
        try Data(repeating: 0, count: photo.count).write(to: files.getUrl(path))
        _ = try await fixture.askToView("out/a.jpg")
        #expect(fixture.camera.preview.shot == nil)
        _ = try await fixture.askToRun("receptor cam photo")
    }
}
