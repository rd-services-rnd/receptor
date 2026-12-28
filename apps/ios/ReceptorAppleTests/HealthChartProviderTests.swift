import CoreGraphics
import Foundation
import ReceptorCore
import ReceptorProtocol
import Testing
import UIKit
@testable import Receptor

struct HealthChartProviderTests {
    private struct BlankDrawing: HealthChartDrawing {
        @MainActor
        func draw(_ summary: HealthSummary, zone: TimeZone, locale: Locale) -> HealthChartImage? {
            nil
        }
    }

    private static let line = "health chart steps --json"

    private let source = HealthFake(totals: [.steps: HealthFake.listDays(8311), .heartRate: HealthFake.listDays(71)])

    private func build(
        files: any OutputFiles,
        drawing: any HealthChartDrawing = SystemHealthChartDrawing(),
        isUnlocked: Bool = true
    ) -> HealthChartProvider {
        HealthChartProvider(
            source: source,
            environment: CapabilityFixture.buildEnvironment(files: files),
            drawing: drawing,
            locale: Locale(identifier: "en_AU"),
            isUnlocked: { isUnlocked }
        )
    }

    private func view(_ fixture: FileRootsFixture, path: String, connectionId: String, state: OwnerState) async throws -> ToolResult {
        let viewer = AppFileViewer(
            roots: fixture.roots,
            readOwnerState: { state },
            audit: AuditLog(store: InMemoryAuditStore(), clock: FixedClock(nowValueMs: 1)),
            references: .buildInMemory(),
            clock: FixedClock(nowValueMs: 1),
            asker: RecordingAsker(answer: nil)
        )
        let arguments: [String: JsonValue] = ["path": .string(path)]
        let input = try ViewInput.parse(arguments, recordInputFailure: { _ in })
        return try await viewer.view(input: input, arguments: arguments, context: OwnerFixture.buildContext(connectionId: connectionId))
    }

    private func isThere(_ url: URL) -> Bool {
        FileManager.default.fileExists(atPath: url.path(percentEncoded: false))
    }

    private func getPath(_ outcome: CommandOutcome) throws -> String {
        let fields = try #require(JSONSerialization.jsonObject(with: Data(outcome.output.utf8)) as? [String: Any])
        return try #require(fields["path"] as? String)
    }

    @Test(arguments: ["steps", "heart_rate"], HealthPeriod.allCases)
    func theChartIsAPictureInTheHealthFolder(type: String, period: HealthPeriod) async throws {
        let files = MemoryOutputFiles()
        let outcome = try await CapabilityFixture.run(build(files: files), "health chart \(type) --days \(period.days) --json")

        #expect(outcome.exitCode == .ok, "\(outcome.output)")
        let path = try getPath(outcome)
        #expect(files.paths == [path])
        #expect(path == "out/health/health-chart-\(type)-\(period.days)-\(CapabilityFixture.nowMs / 1000).png")
        let picture = try #require(files.find(path).flatMap(UIImage.init(data:))?.cgImage)
        let size = HealthChartPicture.size
        #expect(CGFloat(picture.width) == size.width * SystemHealthChartDrawing.scale)
        #expect(CGFloat(picture.height) == size.height * SystemHealthChartDrawing.scale)
    }

    @Test func theReplyHasNoValue() async throws {
        let outcome = try await CapabilityFixture.run(build(files: MemoryOutputFiles()), Self.line)

        #expect(!outcome.output.contains("8311") && !outcome.output.contains("8,311"))
    }

    @Test func aBlankPictureIsARefusalAndNoFile() async throws {
        let files = MemoryOutputFiles()
        let outcome = try await CapabilityFixture.run(build(files: files, drawing: BlankDrawing()), Self.line)

        #expect(outcome == .refused(HealthChartProvider.blankRefusal))
        #expect(files.paths.isEmpty)
    }

    @Test func aPhoneLockedWhileDrawingIsARefusalAndNoFile() async throws {
        let files = MemoryOutputFiles()
        let outcome = try await CapabilityFixture.run(build(files: files, isUnlocked: false), Self.line)

        #expect(outcome.output.hasPrefix("receptor: locked: The phone is locked"))
        #expect(files.paths.isEmpty)
    }

    @Test func nothingToDrawIsARefusalThatDoesNotClaimNoActivity() async throws {
        let files = MemoryOutputFiles()
        let outcome = try await CapabilityFixture.run(build(files: files), "health chart weight")

        #expect(outcome.output.hasPrefix("receptor: not-found: Nothing for weight was shared with Receptor or recorded"))
        #expect(files.paths.isEmpty)
    }

    @Test func viewShowsTheChartToTheAgentThatMadeItAndToNoOther() async throws {
        let fixture = try FileRootsFixture()
        defer { fixture.delete() }
        let path = try getPath(try await CapabilityFixture.run(build(files: fixture.roots), Self.line))
        let state = OwnerFixture.buildState(agentIds: ["c1", "c2"])

        let own = try await view(fixture, path: path, connectionId: "c1", state: state)
        #expect(!own.isError)
        #expect(own.content.first?["type"] == .string("image"))

        let other = try await view(fixture, path: path, connectionId: "c2", state: state)
        #expect(other.isError)
        #expect(!other.content.contains { $0["type"] == .string("image") })

        let withdrawn = OwnerFixture.buildState(healthConsent: nil, agentIds: ["c1", "c2"])
        #expect(try await view(fixture, path: path, connectionId: "c1", state: withdrawn).isError)
    }

    @Test func theChartFileIsProtectedAndStaysOutOfBackupsAndICloud() async throws {
        let fixture = try FileRootsFixture()
        defer { fixture.delete() }
        let path = try getPath(try await CapabilityFixture.run(build(files: fixture.roots), Self.line))
        let url = try #require(try fixture.roots.scopedRoots(to: "c1").findLocation(path)).url
        let values = try url.resourceValues(forKeys: [.isExcludedFromBackupKey, .isUbiquitousItemKey])

        #expect(HealthFiles.writingOptions.contains(.completeFileProtection))
        #expect(values.isExcludedFromBackup == true)
        #expect(values.isUbiquitousItem != true)
        #expect(HealthFiles.buildDefault().outUrl.path().hasPrefix(URL.cachesDirectory.resolvingSymlinksInPath().path()))
    }

    @Test func theChartFileCannotBeSharedCopiedOrSavedToPhotos() async throws {
        let sending = try FileSendFixture()
        defer { sending.fixture.delete() }
        let path = try getPath(try await CapabilityFixture.run(build(files: sending.fixture.roots), Self.line))

        #expect(try await CapabilityFixture.run(sending.share, ["files", "share", path]) == .refused(HealthFiles.refusal))
        #expect(sending.links.listLive().isEmpty)
        let copy = try await CapabilityFixture.run(sending.fixture.filesProvider, ["files", "read", path, "--out", "copy.png"])
        #expect(copy == .refused(HealthFiles.refusal))
        let own = try sending.fixture.roots.scopedRoots(to: "c1")
        await #expect(throws: HealthFiles.refusal) { try await WorkspaceMedia.read(path, roots: own) }
    }

    @Test func theChartFileGoesAfterADayOrWhenAccessEnds() async throws {
        let fixture = try FileRootsFixture()
        defer { fixture.delete() }
        let files = HealthFiles(outUrl: fixture.root.appending(path: "out"))
        let nowMs = SystemClock().nowMs()
        func make() async throws -> URL {
            let path = try getPath(try await CapabilityFixture.run(build(files: fixture.roots), Self.line))
            return try #require(try fixture.roots.scopedRoots(to: "c1").findLocation(path)).url
        }

        let url = try await make()
        files.sweep(OwnerFixture.buildState(), nowMs: nowMs)
        #expect(isThere(url))
        files.sweep(OwnerFixture.buildState(), nowMs: nowMs + HealthFiles.keepMs + 60_000)
        #expect(!isThere(url))

        let second = try await make()
        files.sweep(OwnerFixture.buildState(agent: [.files]), nowMs: nowMs)
        #expect(!isThere(second))
    }
}
