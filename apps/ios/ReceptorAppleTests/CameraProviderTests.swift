import Foundation
import ImageIO
import ReceptorCore
import ReceptorProtocol
import Testing
import UIKit
@testable import Receptor

@MainActor
struct CameraProviderTests {
    @Test func aPhotoIsSavedInTheAgentsFolderWithoutMetadata() async throws {
        let fixture = CameraFixture()

        let outcome = try await runApproved(fixture.buildProvider(), "cam photo --lens front --json")

        #expect(outcome.exitCode == .ok)
        let path = try #require(fixture.files.paths.first)
        #expect(path.hasPrefix("out/cam-") && path.hasSuffix(".jpg"))
        #expect(outcome.output.contains(#""lens":"front""#))
        #expect(outcome.output.contains(#""width":40"#) && outcome.output.contains(#""height":30"#))
        let saved = try #require(fixture.files.find(path))
        #expect(Self.listMetadata(FakePhotoCamera.buildPhoto()).isSuperset(of: ["{GPS}"]))
        #expect(Self.listMetadata(saved).isDisjoint(with: ["{GPS}", "{TIFF}", "{MakerApple}", "{IPTC}"]))
        #expect(Self.listExif(saved).isDisjoint(with: ["LensModel", "DateTimeOriginal"]))
        #expect(fixture.preview.shot == nil)
        #expect(await !fixture.camera.isRunning())
    }

    @Test func plainOutputIsOnlyThePath() async throws {
        let fixture = CameraFixture()
        let outcome = try await runApproved(fixture.buildProvider(), "cam photo --out out/desk.jpg")
        #expect(outcome.output == "out/desk.jpg\n")
        #expect(fixture.files.paths == ["out/desk.jpg"])
    }

    @Test(arguments: [IosAccess.denied, .restricted, .notOnDevice])
    func aCameraIosRefusesIsNotAskedAboutInReceptor(access: IosAccess) async throws {
        let provider = CameraFixture().buildProvider(source: FakeCameraSource(access: FakeAccess(access)))
        guard case .refused(let outcome) = await provider.prepare(try CapabilityFixture.parse("cam photo"), caller: CapabilityFixture.caller) else {
            Issue.record("The owner would have been asked")
            return
        }
        #expect(outcome.exitCode == RefusalReason.unavailable.exitCode)
        #expect(outcome.output.contains("Camera"))
    }

    @Test func aMissingLensSaysToTryTheOther() async throws {
        let provider = CameraFixture().buildProvider(source: FakeCameraSource(lenses: [.front]))
        let outcome = try await runApproved(provider, "cam photo")
        #expect(outcome.output.contains("Camera unavailable. Try the other lens."))
    }

    @Test func leavingReceptorBeforeTheCameraOpensTakesNothing() async throws {
        let fixture = CameraFixture(isActive: false)
        let outcome = try await runApproved(fixture.buildProvider(), "cam photo")
        #expect(outcome.exitCode == RefusalReason.declined.exitCode)
        #expect(fixture.files.paths.isEmpty)
        #expect(fixture.preview.shot == nil)
    }

    private enum Ending: CaseIterable {
        case cancel, leave, pause
    }

    @Test(arguments: [0, 1, 2])
    func cancellingLeavingOrPausingDuringTheCountdownSavesNothing(index: Int) async throws {
        let fixture = CameraFixture()
        let provider = fixture.buildProvider()
        let initial = UIApplication.shared.isIdleTimerDisabled
        let running = Task { try await runApproved(provider, "cam photo") }
        while fixture.preview.secondsLeft == nil {
            await Task.yield()
        }

        #expect(UIApplication.shared.isIdleTimerDisabled)
        switch Ending.allCases[index] {
        case .cancel: fixture.preview.cancel()
        case .leave: NotificationCenter.default.post(name: UIApplication.willResignActiveNotification, object: nil)
        case .pause: fixture.state.withLock { $0 = $0.planPauseEverything(atMs: 1).after }
        }

        let outcome = try await running.value
        #expect(UIApplication.shared.isIdleTimerDisabled == initial)
        #expect(outcome.exitCode != .ok)
        #expect(fixture.files.paths.isEmpty)
        #expect(fixture.preview.shot == nil)
        #expect(await !fixture.camera.isRunning())
    }

    @Test func aSecondShotIsRefusedWhileOneIsShown() async throws {
        let fixture = CameraFixture()
        let first = CameraShot(id: "1", agentName: "Claude", lens: .back)
        let ticket = try #require(fixture.preview.reserve("c1"))
        try await fixture.preview.open(first, for: ticket)
        #expect(fixture.preview.reserve("c2") == nil)
        #expect(fixture.preview.reserve("c1") == nil)
        #expect(fixture.preview.shot == first)
        fixture.preview.cancel()
        await fixture.preview.finish(ticket)
        #expect(fixture.preview.shot == nil)
    }

    private func runApproved(_ provider: CameraProvider, _ line: String) async throws -> CommandOutcome {
        var caller = CapabilityFixture.caller
        let ticket = try #require(provider.stage.reserve(caller.connectionId))
        caller.cameraTicket = ticket
        let outcome = try await CapabilityFixture.run(provider, line, caller: caller)
        provider.stage.cancel()
        await provider.stage.finish(ticket)
        return outcome
    }

    private static func readProperties(_ data: Data) -> [String: Any] {
        guard let source = CGImageSourceCreateWithData(data as CFData, nil) else {
            return [:]
        }
        return CGImageSourceCopyPropertiesAtIndex(source, 0, nil) as? [String: Any] ?? [:]
    }

    private static func listMetadata(_ data: Data) -> Set<String> {
        Set(readProperties(data).keys)
    }

    private static func listExif(_ data: Data) -> Set<String> {
        Set((readProperties(data)["{Exif}"] as? [String: Any] ?? [:]).keys)
    }
}
