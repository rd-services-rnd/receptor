import Foundation
import ReceptorCore
import Testing
@testable import Receptor

struct FilesProviderTests {
    private func build(_ fixture: FileRootsFixture) -> FilesProvider {
        FilesProvider(roots: fixture.roots, environment: CapabilityFixture.buildEnvironment(files: fixture.roots))
    }

    @Test func listWithoutAPathShowsBothRoots() async throws {
        let fixture = try FileRootsFixture()
        defer { fixture.delete() }
        try fixture.write("hello", at: "files/notes.txt")
        try fixture.write("x", at: "out/c1/photos/a.jpg")

        let outcome = try await CapabilityFixture.run(build(fixture), "files list --fields path,kind,size_bytes")

        #expect(outcome == .ok("path\tkind\tsize_bytes\nfiles/notes.txt\tfile\t5\nout/photos\tfolder\t\n"))
    }

    @Test func listOfAFolderShowsItsChildren() async throws {
        let fixture = try FileRootsFixture()
        defer { fixture.delete() }
        try fixture.write("x", at: "out/c1/photos/a.jpg")

        let outcome = try await CapabilityFixture.run(build(fixture), "files list out/photos --json --fields path")

        #expect(outcome == .ok("{\"path\":\"out/photos/a.jpg\"}\n"))
    }

    @Test func eachAgentSeesOnlyItsOwnOutFolder() async throws {
        let fixture = try FileRootsFixture()
        defer { fixture.delete() }
        try fixture.write("hello", at: "files/notes.txt")
        let other = CommandCaller(connectionId: "c2", agentName: "ChatGPT", deadline: CapabilityFixture.caller.deadline)
        let provider = build(fixture)
        _ = try await CapabilityFixture.run(provider, "files list --out mine.tsv")

        let ownList = try await CapabilityFixture.run(provider, "files list out --fields path")
        let otherList = try await CapabilityFixture.run(provider, "files list out --fields path", caller: other)
        let otherRead = try await CapabilityFixture.run(provider, "files read out/mine.tsv", caller: other)

        #expect(FileManager.default.fileExists(atPath: fixture.root.appending(path: "out/c1/mine.tsv").path(percentEncoded: false)))
        #expect(ownList == .ok("path\nout/mine.tsv\n"))
        #expect(otherList == .ok("(none)\n"))
        #expect(otherRead.exitCode != .ok)
    }

    @Test func readPrintsText() async throws {
        let fixture = try FileRootsFixture()
        defer { fixture.delete() }
        try fixture.write("line one\nline two\n", at: "files/notes.txt")

        let outcome = try await CapabilityFixture.run(build(fixture), "files read /files/notes.txt")

        #expect(outcome.output == "line one\nline two\n")
    }

    @Test func readWithOutCopiesUnderOut() async throws {
        let fixture = try FileRootsFixture()
        defer { fixture.delete() }
        try fixture.write("abc", at: "files/notes.txt")

        let outcome = try await CapabilityFixture.run(build(fixture), "files read files/notes.txt --out copy.txt")

        #expect(outcome.output == "3 bytes written to out/copy.txt\n")
        #expect(try String(contentsOf: fixture.root.appending(path: "out/c1/copy.txt"), encoding: .utf8) == "abc")
    }

    @Test func outCannotWriteIntoTheOwnersFiles() async throws {
        let fixture = try FileRootsFixture()
        defer { fixture.delete() }
        try fixture.write("abc", at: "files/notes.txt")

        let outcome = try await CapabilityFixture.run(build(fixture), "files read files/notes.txt --out files/evil.txt")

        #expect(outcome.exitCode == .usage)
        #expect(!FileManager.default.fileExists(atPath: fixture.root.appending(path: "files/evil.txt").path(percentEncoded: false)))
    }

    @Test func pathsOutsideTheRootsAreRefused() async throws {
        let fixture = try FileRootsFixture()
        defer { fixture.delete() }

        for path in ["../etc/passwd", "files/../../secret", "/etc/hosts", "Library/x"] {
            let outcome = try await CapabilityFixture.run(build(fixture), ["files", "read", path])
            #expect(outcome.output.hasPrefix("receptor: not-found: Receptor can't reach \(path)."))
        }
    }

    @Test func aSymlinkOutOfARootIsRefused() async throws {
        let fixture = try FileRootsFixture()
        defer { fixture.delete() }
        try fixture.write("secret", at: "elsewhere/secret.txt")
        try FileManager.default.createSymbolicLink(
            at: fixture.root.appending(path: "files/link"),
            withDestinationURL: fixture.root.appending(path: "elsewhere")
        )

        let outcome = try await CapabilityFixture.run(build(fixture), "files read files/link/secret.txt")

        #expect(outcome.output.hasPrefix("receptor: not-found: Receptor can't reach files/link/secret.txt."))
    }

    @Test(arguments: ["read", "hash", "share"])
    func aRootThatIsStillEmptyIsAFolder(command: String) async throws {
        let sharing = try FileSendFixture()
        defer { sharing.fixture.delete() }

        let files = FilesProvider(roots: sharing.fixture.roots, environment: sharing.fixture.environment)
        let provider: any CapabilityProvider = command == "share" ? sharing.share : files
        let outcome = try await CapabilityFixture.run(provider, "files \(command) out")

        #expect(outcome.output.contains("out, because it's a folder."))
    }

    @Test func binaryIsNotPrinted() async throws {
        let fixture = try FileRootsFixture()
        defer { fixture.delete() }
        try fixture.write(Data([0x00, 0x01, 0x02]), at: "files/blob.bin")

        let outcome = try await CapabilityFixture.run(build(fixture), "files read files/blob.bin")

        #expect(outcome.output.hasPrefix("receptor: failed: Receptor can't print files/blob.bin, because it isn't text (3 bytes)."))
    }
}
