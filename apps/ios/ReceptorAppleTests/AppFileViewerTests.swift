import Foundation
import ReceptorCore
import ReceptorProtocol
import Testing
@testable import Receptor

struct AppFileViewerTests {
    private func build(
        _ fixture: FileRootsFixture,
        state: OwnerState = OwnerFixture.buildState(),
        audit: AuditLog? = nil,
        references: ActivityReferences = .buildInMemory(),
        asker: RecordingAsker = RecordingAsker(answer: nil)
    ) -> AppFileViewer {
        AppFileViewer(
            roots: fixture.roots,
            readOwnerState: { state },
            audit: audit ?? AuditLog(store: InMemoryAuditStore(), clock: FixedClock(nowValueMs: 1)),
            references: references,
            clock: FixedClock(nowValueMs: 1),
            asker: asker
        )
    }

    private func view(_ viewer: AppFileViewer, _ arguments: [String: JsonValue]) async throws -> ToolResult {
        let input = try ViewInput.parse(arguments, recordInputFailure: { _ in })
        return try await viewer.view(input: input, arguments: arguments, context: OwnerFixture.buildContext())
    }

    private func text(_ result: ToolResult) -> String {
        result.content.compactMap { $0["text"]?.stringValue }.joined()
    }

    @Test func aViewedFileCanBeOpenedFromItsActivityEntry() async throws {
        let fixture = try FileRootsFixture()
        defer { fixture.delete() }
        try fixture.write("hello", at: "files/a.txt")
        let audit = AuditLog(store: InMemoryAuditStore(), clock: FixedClock(nowValueMs: 1))
        let references = ActivityReferences.buildInMemory()

        _ = try await view(build(fixture, audit: audit, references: references), ["path": .string("files/a.txt")])
        _ = try await view(build(fixture, audit: audit, references: references), ["path": .string("files/gone.txt")])

        let entries = audit.recent(limit: 2).sorted { $0.seq < $1.seq }
        guard case .file(let path, let version)? = references.findEntry(seq: entries[0].seq)?.items.first else {
            Issue.record("The viewed file was not kept")
            return
        }
        #expect(path == "files/a.txt")
        #expect(version?.sizeBytes == 5)
        #expect(references.findEntry(seq: entries[1].seq) == nil)
    }

    @Test func pathsOutsideTheRootsAreRefused() async throws {
        let fixture = try FileRootsFixture()
        defer { fixture.delete() }

        for path in ["/etc/hosts", "files/../../x", "Library/Preferences/a.plist"] {
            let result = try await view(build(fixture), ["path": .string(path)])
            #expect(result.isError)
            #expect(text(result) == "Can't show \(path): view only shows files under files/, shared/ and out/. " + FileReachText.askHint)
        }
    }

    @Test func textComesBackByLineRange() async throws {
        let fixture = try FileRootsFixture()
        defer { fixture.delete() }
        try fixture.write("one\ntwo\nthree\nfour\n", at: "files/notes.txt")
        let audit = AuditLog(store: InMemoryAuditStore(), clock: FixedClock(nowValueMs: 1))

        let result = try await view(build(fixture, audit: audit), ["path": .string("files/notes.txt"), "lines": .string("2-3")])

        #expect(!result.isError)
        #expect(text(result) == "two\nthree\n[lines 2-3; ask for lines=\"4-203\" for more]")
        #expect(audit.recent(limit: 1).first?.detail == "files/notes.txt")
        #expect(audit.recent(limit: 1).first?.action == "view")
    }

    @Test func askMeFirstAsksBeforeShowingAFile() async throws {
        let fixture = try FileRootsFixture()
        defer { fixture.delete() }
        try fixture.write("secret\n", at: "files/notes.txt")
        let asker = RecordingAsker(answer: Reasons.fail(.declined, "the owner didn't allow this on the phone."))

        let result = try await view(
            build(fixture, state: OwnerFixture.buildState(mode: .askMeFirst), asker: asker),
            ["path": .string("files/notes.txt")]
        )

        #expect(result.isError)
        #expect(!text(result).contains("secret"))
        #expect(asker.lines == ["view files/notes.txt"])
    }

    @Test func carefulShowsAFileWithoutAsking() async throws {
        let fixture = try FileRootsFixture()
        defer { fixture.delete() }
        try fixture.write("plain\n", at: "files/notes.txt")
        let asker = RecordingAsker(answer: nil)

        let result = try await view(build(fixture, asker: asker), ["path": .string("files/notes.txt")])

        #expect(!result.isError)
        #expect(asker.lines.isEmpty)
    }

    @Test func theEndOfTheFileIsMarked() async throws {
        let fixture = try FileRootsFixture()
        defer { fixture.delete() }
        try fixture.write("one\ntwo", at: "out/c1/a.txt")

        let result = try await view(build(fixture), ["path": .string("out/a.txt")])

        #expect(text(result) == "one\ntwo[lines 1-2, end of file]")
    }

    @Test func imagesComeBackAsImageContentScaledToMaxPx() async throws {
        let fixture = try FileRootsFixture()
        defer { fixture.delete() }
        try fixture.write(TestImages.buildPng(width: 400, height: 200), at: "out/c1/photos/a.png")

        let result = try await view(build(fixture), ["path": .string("out/photos/a.png"), "max_px": .int(100)])

        #expect(!result.isError)
        #expect(result.content.first?["type"] == .string("image"))
        #expect(result.content.first?["mimeType"] == .string("image/png"))
        #expect(text(result) == "out/photos/a.png: 400×200, shown at 100×50")
    }

    @Test(arguments: ["30,0,20,20", "1,0,\(Int.max),10", "0,\(Int.max),10,1"])
    func aCropOutsideTheImageIsRefused(crop: String) async throws {
        let fixture = try FileRootsFixture()
        defer { fixture.delete() }
        try fixture.write(TestImages.buildPng(width: 40, height: 20), at: "out/c1/a.png")

        let result = try await view(build(fixture), ["path": .string("out/a.png"), "crop": .string(crop)])

        #expect(result.isError)
        #expect(text(result) == "crop must fit inside the 40×20 image")
    }

    @Test func theOwnersFilesNeedTheFilesAbility() async throws {
        let fixture = try FileRootsFixture()
        defer { fixture.delete() }
        try fixture.write("x", at: "files/a.txt")
        let state = OwnerFixture.buildState(agent: [.photos])

        let result = try await view(build(fixture, state: state), ["path": .string("files/a.txt")])

        #expect(result.isError)
        #expect(text(result).hasPrefix("receptor: ability-off: Claude may not use Files."))
    }

    @Test func nothingIsShownWhilePaused() async throws {
        let fixture = try FileRootsFixture()
        defer { fixture.delete() }
        try fixture.write("x", at: "out/c1/a.txt")
        let state = OwnerFixture.buildState(pause: .paused(atMs: 1))

        let result = try await view(build(fixture, state: state), ["path": .string("out/a.txt")])

        #expect(result.isError)
        #expect(text(result).hasPrefix("receptor: paused: the owner paused Receptor on the phone."))
    }

    @Test func foldersAndBinaryAreExplained() async throws {
        let fixture = try FileRootsFixture()
        defer { fixture.delete() }
        try fixture.write(Data([0, 1, 2, 3]), at: "out/c1/blob.bin")

        let folder = try await view(build(fixture), ["path": .string("out")])
        let binary = try await view(build(fixture), ["path": .string("out/blob.bin")])

        #expect(text(folder) == "Can't show out: it's a folder. Use receptor files list out.")
        #expect(text(binary) == "Can't show out/blob.bin: it's binary (4 bytes). view shows text and images.")
    }

    @Test func anotherAgentsOutFolderIsNotShown() async throws {
        let fixture = try FileRootsFixture()
        defer { fixture.delete() }
        try fixture.write("theirs", at: "out/c2/notes.txt")

        let result = try await view(build(fixture), ["path": .string("out/notes.txt")])

        #expect(result.isError)
        #expect(!text(result).contains("theirs"))
    }

    @Test func healthFilesNeedAppleHealthForThisAgent() async throws {
        let fixture = try FileRootsFixture()
        defer { fixture.delete() }
        try fixture.write("82.4 kg", at: "out/c1/health/weight.tsv")
        let withoutAgent = OwnerFixture.buildState(agent: [.files])
        let withoutConsent = OwnerFixture.buildState(healthConsent: nil)

        for path in ["out/health/weight.tsv", "out/HEALTH/weight.tsv", "out/./health/weight.tsv"] {
            for state in [withoutAgent, withoutConsent] {
                let result = try await view(build(fixture, state: state), ["path": .string(path)])
                #expect(result.isError)
                #expect(!text(result).contains("82.4"))
            }
        }
        let shown = try await view(build(fixture), ["path": .string("out/health/weight.tsv")])
        #expect(text(shown).hasPrefix("82.4 kg"))
    }
}
