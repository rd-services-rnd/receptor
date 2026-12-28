import Foundation
import Testing
@testable import ReceptorCore

@Suite("File links") struct FileLinksTests {
    private static func parse(_ argv: [String]) throws -> FilesShareInput {
        try FilesShareInput.parse(try IosCommandCall.parse(argv: ["files", "share"] + argv))
    }

    @Test("A link lasts an hour unless --ttl says otherwise, and never more than 7 days")
    func lifetime() throws {
        #expect(try Self.parse(["files/a"]).terms.ttlMs == 3_600_000)
        #expect(try Self.parse(["files/a", "--ttl", "30m"]).terms.ttlMs == 1_800_000)
        #expect(try Self.parse(["files/a", "--ttl", "90"]).terms.ttlMs == 90_000)
        #expect(try Self.parse(["files/a", "--ttl", "7D"]).terms.ttlMs == FilesShareInput.maxTtlMs)
        #expect(throws: UsageError("--ttl can be at most 7d")) { try Self.parse(["files/a", "--ttl", "8d"]) }
        #expect(throws: UsageError("'soon' isn't a duration like 30m, 2h or 7d")) { try Self.parse(["files/a", "--ttl", "soon"]) }
        #expect(throws: UsageError("Duration is too long")) { try Self.parse(["files/a", "--ttl", "9999999999999999999d"]) }
    }

    @Test("The words for a link give the time it is made with", arguments: [
        ([], "1 hour"),
        (["--ttl", "7d"], "7 days"),
        (["--ttl", "1d"], "1 day"),
        (["--ttl", "150m"], "2 hours 30 minutes"),
        (["--ttl", "90"], "1 minute 30 seconds"),
        (["--once"], "1 hour, one download"),
    ])
    func words(options: [String], worksFor: String) throws {
        #expect(try Self.parse(["files/a"] + options).terms.worksFor == worksFor)
    }

    @Test("A link anyone can use says so, and a link for one device doesn't")
    func access() throws {
        #expect(try Self.parse(["files/a"]).terms.accessNote == "Anyone with the link can download it.")
        #expect(try Self.parse(["files/a", "--device", "kitchen-pad"]).terms.accessNote == nil)
    }

    @Test("One known device can be named")
    func device() throws {
        #expect(try Self.parse(["files/a", "--device", "kitchen-pad"]).device?.value == "kitchen-pad")
        #expect(throws: UsageError("Choose one device.")) { try Self.parse(["files/a", "--device", "a", "--device", "b"]) }
        #expect(throws: UsageError("Choose a device from receptor devices.")) { try Self.parse(["files/a", "--device", "all"]) }
    }

    @Test("A path under photos/ names a photo, and any other path a file")
    func sources() {
        #expect(FilesShareSource.find("photos/AB-1/L0/001") == .photo(id: "AB-1/L0/001"))
        #expect(FilesShareSource.find("photos/") == .file(path: "photos/"))
        #expect(FilesShareSource.find("out/photos/a.jpg") == .file(path: "out/photos/a.jpg"))
    }

    @Test("Revoking needs all or at least six characters of the id")
    func revokeInput() throws {
        func parse(_ id: String) throws -> FileLinkTarget {
            try FilesRevokeInput.parse(try IosCommandCall.parse(argv: ["files", "revoke", id]))
        }
        #expect(try parse("all") == .all)
        #expect(try parse("abcdef") == .id(prefix: "abcdef"))
        #expect(throws: UsageError("give at least 6 characters of the id")) { try parse("abcde") }
        #expect([0, 1, 2].map(FilesRevokeInput.buildSummary) == ["revoked 0 links", "revoked 1 link", "revoked 2 links"])
    }

    @Test("A link address holds the route, the token and the encoded name")
    func address() throws {
        let link = try FileLinkFixture().create(name: "Été & co.pdf")
        let route = try #require(GatewayRoute.find("0123456789ab.\(String(repeating: "0", count: 32))."))
        #expect(link.buildUrl(origin: "https://mcp.example", route: route)
            == "https://mcp.example/f/\(route.prefix)\(link.token)/%C3%89t%C3%A9%20%26%20co.pdf")
        #expect(FileLink.formatTime(1_760_000_000_123) == "2025-10-09T08:53:20Z")
        #expect(link.token.count == 32)
        #expect(link.id == String(link.token.prefix(8)))
    }

    @Test("A link stops at its expiry and survives a restart until then")
    func expiry() throws {
        let fixture = FileLinkFixture()
        let link = try fixture.create()
        let restarted = fixture.restart()
        #expect(restarted.findDownloadable(token: link.token) == link)
        fixture.clock.advance(ms: 1000)
        #expect(restarted.findDownloadable(token: link.token) == nil)
        #expect(!restarted.claim(token: link.token))
        #expect(restarted.listLive().isEmpty)
    }

    @Test("A once link refuses a second download while the first runs, and ends when the first finishes")
    func onceLink() throws {
        let fixture = FileLinkFixture()
        let link = try fixture.create(isOnce: true)
        #expect(fixture.links.claim(token: link.token))
        #expect(!fixture.links.claim(token: link.token))
        #expect(fixture.links.findDownloadable(token: link.token) == nil)
        fixture.links.finish(link, isSent: false)
        #expect(fixture.links.claim(token: link.token))
        fixture.links.finish(link, isSent: true)
        #expect(!fixture.links.claim(token: link.token))
        #expect(fixture.store.find() == .empty)
    }

    @Test("A used once link stays used when it can't be saved, and says so in the log")
    func onceLinkNotSaved() throws {
        let fixture = FileLinkFixture()
        let link = try fixture.create(isOnce: true)
        _ = fixture.links.claim(token: link.token)
        fixture.store.failSaves()
        fixture.links.finish(link, isSent: true)
        #expect(!fixture.links.claim(token: link.token))
        #expect(fixture.log.list() == [FileLinks.useNotSavedEvent])
    }

    @Test("An agent lists and ends only its own links, newest first")
    func ownLinks() throws {
        let fixture = FileLinkFixture()
        let first = try fixture.create()
        let second = try fixture.create()
        let other = try fixture.create(connectionId: "c2")
        #expect(fixture.links.listLive(connectionId: "c1") == [second, first])
        #expect(try fixture.links.revoke(.id(prefix: other.id), connectionId: "c1", by: .agent) == 0)
        #expect(try fixture.links.revoke(.id(prefix: first.id), connectionId: "c1", by: .agent) == 1)
        #expect(try fixture.links.revoke(.all, connectionId: "c1", by: .agent) == 1)
        #expect(fixture.links.listLive() == [other])
        fixture.links.endAll(connectionId: "c2")
        #expect(fixture.store.find() == .empty)
    }

    @Test("A link that can't be saved is not handed out, and an ended one stays ended")
    func failedSaves() throws {
        let fixture = FileLinkFixture()
        let link = try fixture.create()
        fixture.store.failSaves()
        #expect(throws: Reasons.fail(.failed, FileLinks.notSavedMessage)) { try fixture.create() }
        #expect(fixture.links.listLive() == [link])
        #expect(throws: Reasons.fail(.failed, FileLinks.notEndedMessage)) {
            try fixture.links.revoke(.all, connectionId: "c1", by: .agent)
        }
        #expect(fixture.links.findDownloadable(token: link.token) == nil)
    }

    @Test("Upload links are stored beside the share links")
    func storedUploads() throws {
        let file = FileLinksFile(links: [], uploads: [
            UploadLink(token: "token", connectionId: "c1", folder: "out/inbox", maxBytes: 5, expiresAtMs: 9),
        ])
        let stored = """
        {"content":{"links":[],"uploads":[{"connectionId":"c1","expiresAtMs":9,"folder":"out\\/inbox","maxBytes":5,"token":"token"}]},"version":1}
        """
        #expect(String(decoding: try VersionedFile.build(file), as: UTF8.self) == stored)
        #expect(try VersionedFile.parse(Data(stored.utf8), as: FileLinksFile.self) == file)
    }

    @Test("Stored links keep their shape, and a file from a newer build is refused")
    func storedFile() throws {
        let link = FileLink(
            token: "token", connectionId: "c1", path: "files/a", name: "a",
            version: FileVersion(sizeBytes: 5, modifiedMs: nil), expiresAtMs: 9, isOnce: true
        )
        let stored = """
        {"content":{"links":[{"connectionId":"c1","expiresAtMs":9,"isOnce":true,"name":"a","path":"files\\/a","token":"token","version":{"sizeBytes":5}}]},"version":1}
        """
        #expect(String(decoding: try VersionedFile.build(FileLinksFile(links: [link])), as: UTF8.self) == stored)
        #expect(try VersionedFile.parse(Data(stored.utf8), as: FileLinksFile.self).links == [link])
        #expect(try VersionedFile.parse(Data(stored.utf8), as: FileLinksFile.self).uploads.isEmpty)
        #expect(throws: VersionedFileError.newerVersion(2)) {
            try VersionedFile.parse(Data("{\"version\":2,\"content\":{}}".utf8), as: FileLinksFile.self)
        }
    }
}
