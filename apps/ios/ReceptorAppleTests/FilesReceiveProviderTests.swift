import Foundation
import Testing
@testable import Receptor
@testable import ReceptorCore

struct FilesReceiveProviderTests {
    private func readRecord(_ outcome: CommandOutcome) throws -> [String: Any] {
        try #require(JSONSerialization.jsonObject(with: Data(outcome.output.utf8)) as? [String: Any])
    }

    private func upload(_ names: [String], text: String = "hello") -> [ReceivedFile] {
        names.map { ReceivedFile(name: .parse($0, nowMs: 7), bytes: Data(text.utf8)) }
    }

    private func readText(_ sending: FileSendFixture, _ path: String) throws -> String {
        try String(contentsOf: sending.fixture.getUrl(path), encoding: .utf8)
    }

    @Test func anUploadLinkIsMadeAndListed() async throws {
        let sending = try FileSendFixture()
        defer { sending.fixture.delete() }

        let made = try readRecord(try await CapabilityFixture.run(sending.receive, "files receive --json"))
        let link = try #require(sending.links.listLiveUploads(connectionId: "c1").first)
        let listed = try readRecord(try await CapabilityFixture.run(sending.list, "files links --json"))

        #expect(Set(made.keys) == ["url", "dir", "expires", "note"])
        #expect((made["url"] as? String)?.hasSuffix("." + link.token) == true)
        #expect(made["dir"] as? String == "out/inbox")
        #expect(made["note"] as? String == "Uploads through the Receptor address can be up to 4 MB.")
        #expect(listed["kind"] as? String == "upload")
        #expect(listed["path"] as? String == "out/inbox")
        #expect(listed["once"] as? Bool == true)
    }

    @Test func aFileLandsInItsAgentsOwnFolderAndNeverReplacesOne() throws {
        let sending = try FileSendFixture()
        defer { sending.fixture.delete() }
        let link = UploadLink(token: "t", connectionId: "c1", folder: "out/inbox", maxBytes: 9, expiresAtMs: 9)
        let files = sending.receive.files

        let first = try files.save(upload(["a.txt"]), link: link)
        let second = try files.save(upload(["a.txt", "a.txt"], text: "again"), link: link)

        #expect(first == [SavedUpload(name: "a.txt", path: "out/inbox/a.txt")])
        #expect(second.map(\.path) == ["out/inbox/a-1.txt", "out/inbox/a-2.txt"])
        #expect(try readText(sending, "out/c1/inbox/a.txt") == "hello")
        #expect(try readText(sending, "out/c1/inbox/a-2.txt") == "again")

        files.discard(second, link: link)
        let left = try FileManager.default.contentsOfDirectory(atPath: sending.fixture.getUrl("out/c1/inbox").path(percentEncoded: false))
        #expect(left == ["a.txt"])
    }

    @Test func aFileThatArrivedCanBeOpenedFromItsActivityEntry() throws {
        let sending = try FileSendFixture()
        defer { sending.fixture.delete() }
        let link = UploadLink(token: "t", connectionId: "c1", folder: "out/inbox", maxBytes: 9, expiresAtMs: 9)
        let files = sending.receive.files
        let saved = try #require(try files.save(upload(["a.txt"]), link: link).first)

        guard case .file(let path, let version)? = files.findActivityItem(saved, link: link) else {
            Issue.record("The file that arrived can't be found")
            return
        }

        #expect(path == "out/inbox/a.txt")
        #expect(version?.sizeBytes == 5)
    }

    @Test(arguments: ["../c2", "/etc", "out/health", "health/day", "taken"])
    func aFolderTheAgentCantReceiveIntoIsRefused(folder: String) async throws {
        let sending = try FileSendFixture()
        defer { sending.fixture.delete() }
        try sending.fixture.write("x", at: "out/c1/taken")

        let outcome = try await CapabilityFixture.run(sending.receive, "files receive --to \(folder)")

        #expect(outcome.output.contains(FilesFetchInput.foreignFolderMessage))
        #expect(sending.links.listLiveUploads(connectionId: "c1").isEmpty)
    }

    @Test func aFileCantTakeThePlaceOfTheHealthFolder() throws {
        let sending = try FileSendFixture()
        defer { sending.fixture.delete() }
        let link = UploadLink(token: "t", connectionId: "c1", folder: "out", maxBytes: 9, expiresAtMs: 9)

        #expect(try sending.receive.files.save(upload(["Health"]), link: link).map(\.path) == ["out/Health-1"])
    }

    @Test func aFolderLinkedToAnotherAgentsFilesIsRefused() throws {
        let sending = try FileSendFixture()
        defer { sending.fixture.delete() }
        try sending.fixture.write("x", at: "out/c2/a.txt")
        try sending.fixture.write("x", at: "out/c1/b.txt")
        try FileManager.default.createSymbolicLink(at: sending.fixture.getUrl("out/c1/inbox"), withDestinationURL: sending.fixture.getUrl("out/c2"))
        let link = UploadLink(token: "t", connectionId: "c1", folder: "out/inbox", maxBytes: 9, expiresAtMs: 9)

        #expect(throws: CommandFailure.self) { try sending.receive.files.save(upload(["c.txt"]), link: link) }
        #expect(!FileManager.default.fileExists(atPath: sending.fixture.getUrl("out/c2/c.txt").path(percentEncoded: false)))
    }

    @Test func aPausedAgentGetsNoUploadLink() async throws {
        let sending = try FileSendFixture(findRefusal: { _ in .agentPaused })
        defer { sending.fixture.delete() }

        let outcome = try await CapabilityFixture.run(sending.receive, "files receive")

        #expect(outcome.exitCode != .ok)
        #expect(sending.links.listLiveUploads(connectionId: "c1").isEmpty)
    }
}
