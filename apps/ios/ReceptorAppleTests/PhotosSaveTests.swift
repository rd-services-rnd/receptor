import Foundation
import Photos
import ReceptorCore
import ReceptorProtocol
import Testing
@testable import Receptor

private final class MediaBundle {}

struct PhotosSaveTests {
    private func clip() throws -> Data {
        let url = try #require(Bundle(for: MediaBundle.self).url(forResource: "BlueFrame", withExtension: "mp4"))
        return try Data(contentsOf: url)
    }

    @Test func recogniseVideoByContent() async throws {
        let temporary = try TemporaryFolder()
        defer { temporary.delete() }
        let roots = try AppFileRoots(urls: [.out: temporary.root]).scopedRoots(to: "c1")
        _ = try roots.write(clip(), to: "out/clip.jpg")
        let media = try await WorkspaceMedia.read("out/clip.jpg", roots: roots)
        #expect(media.isVideo)
        #expect(!media.picture.isEmpty)
        #expect(media.mimeType == "video/mp4")
    }

    @Test func pathsOutsideTheAgentAndInvalidMediaAreRefused() async throws {
        let temporary = try TemporaryFolder()
        defer { temporary.delete() }
        let roots = AppFileRoots(urls: [.out: temporary.root, .files: temporary.root])
        let own = try roots.scopedRoots(to: "c1")
        let foreign = try roots.scopedRoots(to: "c2")
        let image = TestImages.buildPng(width: 12, height: 9)
        _ = try foreign.write(image, to: "out/image")
        _ = try own.write(Data("text".utf8), to: "out/fake.png")
        _ = try own.write(Data(), to: "out/empty")
        let link = temporary.root.appending(path: "c1/link")
        try FileManager.default.createSymbolicLink(at: link, withDestinationURL: temporary.root.appending(path: "c2"))
        for path in ["out/../c2/image", "out/link/image", "files/c2/image", "/out/image", "out/empty", "out/fake.png", "out"] {
            await #expect(throws: (any Error).self) { try await WorkspaceMedia.read(path, roots: own) }
        }
        let large = temporary.root.appending(path: "c1/large")
        try image.write(to: large)
        let handle = try FileHandle(forWritingTo: large)
        try handle.truncate(atOffset: 100_000_001)
        try handle.close()
        await #expect(throws: (any Error).self) { try await WorkspaceMedia.read("out/large", roots: own) }
        _ = try own.write(image, to: "out/photo.mov")
        let media = try await WorkspaceMedia.read("out/photo.mov", roots: own)
        #expect(media.mimeType == "image/png")
    }

    @Test func theFileThatWasShownIsTheOneThatIsSaved() async throws {
        let temporary = try TemporaryFolder()
        defer { temporary.delete() }
        let own = try AppFileRoots(urls: [.out: temporary.root]).scopedRoots(to: "c1")
        let shown = TestImages.buildPng(width: 12, height: 9)
        _ = try own.write(shown, to: "out/a.png")

        let media = try await WorkspaceMedia.read("out/a.png", roots: own)
        _ = try own.write(TestImages.buildPng(width: 40, height: 40), to: "out/a.png")

        #expect(try Data(contentsOf: media.snapshot.url) == shown)
        #expect(media.sizeBytes == shown.count)
    }

    @MainActor
    @Test func theOwnerSeesTheFileBeforeItIsSaved() async throws {
        let fixture = try RequestFixture(mode: .careful)
        defer { fixture.delete() }
        let files = fixture.sharing.fixture
        try files.write("", at: "out/c1/Garden.png")
        let image = TestImages.buildPng(width: 32, height: 18)
        try image.write(to: files.getUrl("out/c1/Garden.png"))

        let request = try await fixture.askToRun("receptor photos save out/Garden.png --why 'For your album'")

        guard case .save(let media) = request.subject else {
            Issue.record("The request doesn't show the file")
            return
        }
        #expect(media.name == "Garden.png")
        #expect(media.sizeBytes == Int64(image.count))
        #expect(!media.picture.isEmpty)
        #expect(request.reason == "For your album")
    }

    @MainActor
    @Test(arguments: ["out/missing.png", "out/notes.png"])
    func aFilePhotosCannotTakeIsRefusedWithoutAsking(path: String) async throws {
        let fixture = try RequestFixture(mode: .careful)
        defer { fixture.delete() }
        try fixture.sharing.fixture.write("hello", at: "out/c1/notes.png")

        let (asked, reply) = try await fixture.run("receptor photos save \(path)") { true }

        #expect(asked == nil)
        #expect(reply.isError)
    }

    @Test func aHealthFileIsNeverSavedToPhotos() async throws {
        let temporary = try TemporaryFolder()
        defer { temporary.delete() }
        let own = try AppFileRoots(urls: [.out: temporary.root]).scopedRoots(to: "c1")
        _ = try own.write(TestImages.buildPng(width: 12, height: 9), to: "out/health/image.png")
        try FileManager.default.linkItem(
            at: temporary.root.appending(path: "c1/health/image.png"),
            to: temporary.root.appending(path: "c1/copy.png")
        )

        for path in ["out/health/image.png", "out/copy.png"] {
            await #expect(throws: HealthFiles.refusal) { try await WorkspaceMedia.read(path, roots: own) }
        }
    }

    @Test func accessAnsweredAfterTheCallIsOverSavesNothing() async throws {
        let temporary = try TemporaryFolder()
        defer { temporary.delete() }
        let roots = AppFileRoots(urls: [.out: temporary.root])
        _ = try roots.scopedRoots(to: "c1").write(TestImages.buildPng(width: 12, height: 9), to: "out/a.png")
        let clock = MovingClock(startMs: CapabilityFixture.nowMs)
        let provider = PhotosSaveProvider(
            environment: CommandEnvironment(files: roots, clock: clock, timeZone: .gmt),
            askPermission: {
                clock.advance(ms: 70_000)
                return .authorized
            }
        )

        let outcome = try await CapabilityFixture.run(provider, "photos save out/a.png")

        #expect(outcome == .refused(CallDeadline.buildOver()))
    }

    #if targetEnvironment(simulator)
    @MainActor
    @Test(.enabled(if: PHPhotoLibrary.authorizationStatus(for: .readWrite) == .authorized))
    func saveAndReadBackThroughPhotos() async throws {
        let temporary = try TemporaryFolder()
        defer { temporary.delete() }
        let roots = AppFileRoots(urls: [.out: temporary.root])
        let environment = CapabilityFixture.buildEnvironment(files: roots)
        let own = try roots.scopedRoots(to: "c1")
        let data = TestImages.buildPng(width: 32, height: 18)
        _ = try own.write(data, to: "out/demo.png")
        let clock = SystemClock()
        let store = FileOwnerStore(folder: temporary.folder)
        let audit = AuditLog(store: InMemoryAuditStore(), clock: clock)
        let model = OwnerModel(ownerStore: store, oauthStore: InMemoryOAuthStore(), audit: audit,
                               biometric: CountingBiometric(), clock: clock, status: FileStatusPublisher(folder: temporary.folder))
        let asker = RecordingAsker(answer: nil)
        let references = ActivityReferences.buildInMemory()
        let runner = AppCommandRunner(ownerStore: store, audit: audit, references: references, clock: clock,
                                      providers: [PhotosSaveProvider(environment: environment), PhotosProvider(source: SystemPhotosSource(), environment: environment)],
                                      changes: CapabilityProviders.buildChangeProvider(healthOwners: FileHealthOwnerStore(folder: temporary.folder)),
                                      model: model, asker: asker,
                                      readMarks: ReadMarks(sessions: AgentSessions(instanceId: "instance"), clock: clock), deviceNoun: "iPhone")
        func run(_ words: [String]) async throws -> ToolResult {
            let input = try ExecInput.parse(["cmd": .string("receptor " + words.joined(separator: " "))])
            return try await runner.run(argv: words, stdin: nil, input: input, context: OwnerFixture.buildContext())
        }
        let save = ["photos", "save", "out/demo.png"]
        #expect(store.save(OwnerFixture.buildState(mode: .readOnly)))
        let refused = try await run(save)
        #expect(refused.isError)
        #expect(asker.lines.isEmpty)
        #expect(store.save(OwnerFixture.buildState()))
        let result = try await run(save)
        #expect(asker.lines.count == 1)
        let latest = try #require(audit.recent(limit: 1).first)
        #expect(ActivityLine.build(latest, agentName: "Agent").title == "Saved to Photos")
        #expect(audit.recent(limit: 2).map(\.action) == ["photos.save", "photos.save"])
        guard case .object(let fields) = result.structured, case .string(let output) = fields["output"] else {
            Issue.record("No command output")
            return
        }
        #expect(!result.isError, "\(output)")
        let record = try #require(JSONSerialization.jsonObject(with: Data(output.utf8)) as? [String: Any])
        #expect(Set(record.keys) == ["uri", "name", "mimeType", "sizeBytes"])
        let uri = try #require(record["uri"] as? String)
        #expect(references.findEntry(seq: latest.seq)?.items == [.photo(id: uri, copyPath: "out/demo.png")])
        #expect(record["name"] as? String == "demo.png")
        #expect(record["mimeType"] as? String == "image/png")
        #expect(record["sizeBytes"] as? Int == data.count)
        let read = try await run(["photos", "get", uri, "--out", "out/copy.jpg"])
        #expect(!read.isError)
        let copy = try await WorkspaceMedia.read("out/copy.jpg", roots: own)
        #expect(copy.mimeType == "image/jpeg")
        _ = try own.write(clip(), to: "out/demo.mp4")
        let video = try await run(["photos", "save", "out/demo.mp4", "--json", "--fields", "mimeType"])
        #expect(!video.isError)
        guard case .object(let videoFields) = video.structured else {
            Issue.record("No video output")
            return
        }
        #expect(videoFields["output"] == .string("{\"mimeType\":\"video/mp4\"}\n"))
    }
    #endif
}
