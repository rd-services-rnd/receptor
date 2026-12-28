import Foundation
import ReceptorCore
import Testing
@testable import Receptor

struct HealthFileGuardTests {
    private static let value = "72.4 kg"
    private static let healthPath = "out/c1/health/weight.tsv"

    private func build() throws -> FileSendFixture {
        let sending = try FileSendFixture()
        try sending.fixture.write(Self.value, at: Self.healthPath)
        return sending
    }

    private func expectRefused(_ sending: FileSendFixture, _ path: String) async throws {
        let outcome = try await CapabilityFixture.run(sending.share, ["files", "share", path])
        #expect(outcome == .refused(HealthFiles.refusal), "\(path)")
        #expect(sending.links.listLive().isEmpty, "\(path)")
    }

    private func symlink(_ sending: FileSendFixture, _ path: String, to target: String) throws {
        try FileManager.default.createSymbolicLink(at: sending.fixture.getUrl(path), withDestinationURL: sending.fixture.getUrl(target))
    }

    private func hardLink(_ sending: FileSendFixture, _ path: String, to target: String) throws {
        try FileManager.default.linkItem(at: sending.fixture.getUrl(target), to: sending.fixture.getUrl(path))
    }

    @Test func aRefusalSaysHealthFilesCannotBeShared() {
        #expect(HealthFiles.refusal.message == "Apple Health files can't be copied or shared.")
    }

    @Test(arguments: ["out/health/weight.tsv", "/out/health/weight.tsv", "out/./health//weight.tsv", "out/health", "out"])
    func aHealthFileOrAFolderHoldingOneIsRefused(path: String) async throws {
        let sending = try build()
        defer { sending.fixture.delete() }

        try await expectRefused(sending, path)
    }

    @Test func aHealthFolderInOtherLettersIsRefused() async throws {
        let sending = try FileSendFixture()
        defer { sending.fixture.delete() }
        try sending.fixture.write(Self.value, at: "out/c1/HEALTH/weight.tsv")

        try await expectRefused(sending, "out/HEALTH/weight.tsv")
    }

    @Test func aPathThatClimbsIsRefusedWithoutALink() async throws {
        let sending = try build()
        defer { sending.fixture.delete() }

        let outcome = try await CapabilityFixture.run(sending.share, ["files", "share", "out/photos/../health/weight.tsv"])

        #expect(outcome.exitCode != .ok)
        #expect(sending.links.listLive().isEmpty)
    }

    @Test func aSymlinkToAHealthFileOrFolderIsRefused() async throws {
        let sending = try build()
        defer { sending.fixture.delete() }
        try symlink(sending, "out/c1/notes.tsv", to: Self.healthPath)
        try symlink(sending, "out/c1/notes", to: "out/c1/health")

        try await expectRefused(sending, "out/notes.tsv")
        try await expectRefused(sending, "out/notes/weight.tsv")
        try await expectRefused(sending, "out/notes")
    }

    @Test func aHardLinkToAHealthFileIsRefusedFromEveryRoot() async throws {
        let sending = try build()
        defer { sending.fixture.delete() }
        try sending.fixture.write("x", at: "files/x.txt")
        try sending.fixture.write("x", at: "picked/Folder/x.txt")
        try sending.fixture.share("picked/Folder")
        for path in ["out/c1/notes.tsv", "files/notes.tsv", "picked/Folder/notes.tsv"] {
            try hardLink(sending, path, to: Self.healthPath)
        }

        for path in ["out/notes.tsv", "files/notes.tsv", "shared/Folder/notes.tsv"] {
            try await expectRefused(sending, path)
        }
    }

    @Test(arguments: [false, true])
    func aLinkMadeBeforeTheFileBecameAHealthFileSendsNothing(isHardLink: Bool) async throws {
        let sending = try build()
        defer { sending.fixture.delete() }
        try sending.fixture.write("ordinary", at: "out/c1/notes.tsv")
        _ = try await CapabilityFixture.run(sending.share, "files share out/notes.tsv")
        let made = try #require(sending.links.listLive().first)
        #expect(sending.files.open(made) != nil)

        try FileManager.default.removeItem(at: sending.fixture.getUrl("out/c1/notes.tsv"))
        if isHardLink {
            try hardLink(sending, "out/c1/notes.tsv", to: Self.healthPath)
        } else {
            try symlink(sending, "out/c1/notes.tsv", to: Self.healthPath)
        }

        #expect(sending.files.open(made) == nil)
    }

    @Test func aFileSwappedForAHealthFileAsItOpensIsRefused() throws {
        let sending = try build()
        defer { sending.fixture.delete() }
        let healthFiles = try #require(sending.fixture.roots.healthFiles)
        let handle = try FileHandle(forReadingFrom: sending.fixture.getUrl(Self.healthPath))
        defer { #expect(throws: Never.self) { try handle.close() } }

        #expect(throws: HealthFiles.refusal) { try healthFiles.requireNoHealth(in: handle) }
    }

    @Test func aHealthFileCannotBeCopiedOutOfItsFolder() async throws {
        let sending = try build()
        defer { sending.fixture.delete() }
        try hardLink(sending, "out/c1/notes.tsv", to: Self.healthPath)

        for path in ["out/health/weight.tsv", "out/notes.tsv"] {
            let outcome = try await CapabilityFixture.run(sending.fixture.filesProvider, ["files", "read", path, "--out", "copy.tsv"])
            #expect(outcome == .refused(HealthFiles.refusal))
        }
        #expect(!FileManager.default.fileExists(atPath: sending.fixture.getUrl("out/c1/copy.tsv").path(percentEncoded: false)))
    }

    @Test func anOrdinaryFileBesideTheHealthFolderIsStillSent() async throws {
        let sending = try build()
        defer { sending.fixture.delete() }
        try sending.fixture.write("ordinary", at: "out/c1/healthy.txt")

        let outcome = try await CapabilityFixture.run(sending.share, "files share out/healthy.txt")

        #expect(outcome.exitCode == .ok)
        #expect(sending.links.listLive().count == 1)
    }
}
