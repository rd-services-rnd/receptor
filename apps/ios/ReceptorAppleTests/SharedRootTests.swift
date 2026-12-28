import Foundation
import ReceptorCore
import Testing
@testable import Receptor

struct SharedRootTests {
    @Test func aSharedFolderIsReadWithItsSubfoldersAndLaterFiles() async throws {
        let fixture = try SharedFilesFixture()
        defer { fixture.delete() }
        try fixture.write("one", at: "picked/Invoices/2026/a.txt")
        try fixture.share("picked/Invoices")
        try fixture.write("later", at: "picked/Invoices/b.txt")

        let list = try await CapabilityFixture.run(fixture.filesProvider, "files list shared/Invoices --fields path,kind")
        let nested = try await CapabilityFixture.run(fixture.filesProvider, "files read shared/Invoices/2026/a.txt")
        let later = try await CapabilityFixture.run(fixture.filesProvider, "files read shared/Invoices/b.txt")

        #expect(list == .ok("path\tkind\nshared/Invoices/2026\tfolder\nshared/Invoices/b.txt\tfile\n"))
        #expect(nested.output == "one")
        #expect(later.output == "later")
    }

    @Test func aFolderSharedWithOneAgentIsHiddenFromAnother() async throws {
        let fixture = try SharedFilesFixture()
        defer { fixture.delete() }
        try fixture.write("one", at: "picked/Invoices/a.txt")
        try fixture.share("picked/Invoices")

        let own = try await CapabilityFixture.run(fixture.filesProvider, "files list shared --fields path")
        let list = try await CapabilityFixture.run(
            fixture.filesProvider, "files list shared --fields path", caller: SharedFilesFixture.otherCaller
        )
        let read = try await CapabilityFixture.run(
            fixture.filesProvider, "files read shared/Invoices/a.txt", caller: SharedFilesFixture.otherCaller
        )
        let made = try await CapabilityFixture.run(
            fixture.filesProvider, "files read shared/Nothing/a.txt", caller: SharedFilesFixture.otherCaller
        )

        #expect(own == .ok("path\nshared/Invoices\n"))
        #expect(list == .ok("(none)\n"))
        #expect(read.exitCode != .ok)
        #expect(read.output.replacingOccurrences(of: "Invoices", with: "Nothing") == made.output)
    }

    @Test func nothingBesideTheSharedFolderCanBeReached() async throws {
        let fixture = try SharedFilesFixture()
        defer { fixture.delete() }
        try fixture.write("one", at: "picked/Invoices/a.txt")
        try fixture.write("secret", at: "picked/Private/b.txt")
        try FileManager.default.createSymbolicLink(
            at: fixture.getUrl("picked/Invoices/link"),
            withDestinationURL: fixture.getUrl("picked/Private")
        )
        try fixture.share("picked/Invoices")

        let list = try await CapabilityFixture.run(fixture.filesProvider, "files list shared/Invoices --fields path")

        #expect(list == .ok("path\nshared/Invoices/a.txt\n"))
        for path in ["shared/Invoices/link/b.txt", "shared/Invoices/../Private/b.txt", "shared/Private/b.txt"] {
            let read = try await CapabilityFixture.run(fixture.filesProvider, ["files", "read", path])
            #expect(read.output.hasPrefix("receptor: not-found: "))
            #expect(!read.output.contains("secret"))
        }
    }

    @Test func aFolderThatWasDeletedSaysSo() async throws {
        let fixture = try SharedFilesFixture()
        defer { fixture.delete() }
        try fixture.write("one", at: "picked/Invoices/a.txt")
        try fixture.share("picked/Invoices")
        try FileManager.default.removeItem(at: fixture.getUrl("picked/Invoices"))

        let read = try await CapabilityFixture.run(fixture.filesProvider, "files read shared/Invoices/a.txt")
        let expected = FileReachText.buildMissing("shared/Invoices")

        #expect(read == .refused(expected))
    }

    @Test func aStaleBookmarkIsRenewedAndTheFileStillReads() async throws {
        let fixture = try SharedFilesFixture(bookmarks: PathBookmarks(isStale: true))
        defer { fixture.delete() }
        try fixture.write("one", at: "picked/Invoices/a.txt")
        try fixture.share("picked/Invoices")

        let read = try await CapabilityFixture.run(fixture.filesProvider, "files read shared/Invoices/a.txt")

        #expect(read.output == "one")
        #expect(fixture.shared.store.find().items.map(\.id) == ["i1"])
    }

    @Test func aFileStillInTheCloudIsNotReadAsEmpty() async throws {
        let fixture = try SharedFilesFixture()
        defer { fixture.delete() }
        try fixture.write("placeholder", at: "picked/Invoices/.b.pdf.icloud")
        try fixture.share("picked/Invoices")

        let list = try await CapabilityFixture.run(fixture.filesProvider, "files list shared/Invoices --fields path")

        let read = try await CapabilityFixture.run(fixture.filesProvider, "files read shared/Invoices/b.pdf")

        #expect(list == .ok("path\nshared/Invoices/b.pdf\n"))
        #expect(read.exitCode == .unavailable)
        #expect(!read.output.contains("placeholder"))
    }

    @Test func oneSharedFileIsReadByItsName() async throws {
        let fixture = try SharedFilesFixture()
        defer { fixture.delete() }
        try fixture.write("one", at: "picked/a.txt")
        try fixture.write("two", at: "picked/b.txt")
        try fixture.share("picked/a.txt")

        let read = try await CapabilityFixture.run(fixture.filesProvider, "files read shared/a.txt")
        let other = try await CapabilityFixture.run(fixture.filesProvider, "files read shared/b.txt")

        #expect(read.output == "one")
        #expect(other.exitCode != .ok)
    }

    @Test func aSharedFolderIsNeverWrittenTo() async throws {
        let fixture = try SharedFilesFixture()
        defer { fixture.delete() }
        try fixture.write("one", at: "picked/Invoices/a.txt")
        try fixture.share("picked/Invoices")

        let outcome = try await CapabilityFixture.run(
            fixture.filesProvider, "files read shared/Invoices/a.txt --out shared/Invoices/b.txt"
        )

        #expect(outcome.exitCode == .usage)
        #expect(!FileManager.default.fileExists(atPath: fixture.getUrl("picked/Invoices/b.txt").path(percentEncoded: false)))
    }
}
