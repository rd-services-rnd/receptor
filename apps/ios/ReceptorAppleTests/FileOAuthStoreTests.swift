import Foundation
import ReceptorCore
import Testing
@testable import Receptor

struct FileOAuthStoreTests {
    @Test func scenarioMatchesTheInMemoryStore() throws {
        let temporary = try TemporaryFolder()
        defer { temporary.delete() }

        let expected = OAuthStoreScenario.run(on: InMemoryOAuthStore())
        let actual = OAuthStoreScenario.run(on: FileOAuthStore(folder: temporary.folder))

        #expect(actual == expected)
    }

    @Test func scenarioPinsTheInMemoryBehaviour() {
        let result = OAuthStoreScenario.run(on: InMemoryOAuthStore())

        #expect(result.clients.map(\.clientName) == ["First renamed", "Third"])
        #expect(result.clientCount == 2)
        #expect(result.connectionByGrant?.id == "k2")
        #expect(result.takenCode?.codeHash == "code1")
        #expect(result.secondTake == nil)
        #expect(result.hasCodeOrRefresh == [true, false, false, false, true])
        #expect(result.refreshExpiresAt == [900, 800, nil])
        #expect(result.usedToken?.kind == .usedRefresh)
        #expect(result.usedToken?.replay == OAuthStoreScenario.replay)
        #expect(result.tokenAfterExpiry == nil)
        #expect(result.tokenAfterDelete == nil)
        #expect(result.connections.map(\.id) == ["k2"])
        #expect(result.connections.first?.grant == "g2b")
    }

    @Test func everythingSurvivesReload() throws {
        let temporary = try TemporaryFolder()
        defer { temporary.delete() }
        let first = FileOAuthStore(folder: temporary.folder)
        first.saveClient(OAuthStoreScenario.buildClient("c1", name: "First"))
        first.saveClient(OAuthStoreScenario.buildClient("c0", name: "Zero"))
        first.saveConnection(OAuthStoreScenario.buildConnection("k1", client: "c1", grant: "g1"))
        first.markSignedIn(id: "k1", atMs: 77)
        first.touchConnection(id: "k1", atMs: 88)
        first.saveCode(OAuthStoreScenario.buildCode("code1", connection: "k1", expiresAt: 500))
        first.saveToken(OAuthStoreScenario.buildToken("r1", kind: .refresh, connection: "k1", expiresAt: 800))
        first.markRefreshUsed(tokenHash: "r1", replay: OAuthStoreScenario.replay)

        let second = FileOAuthStore(folder: temporary.folder)

        #expect(second.listClients() == first.listClients())
        #expect(second.listClients().map(\.clientId) == ["c1", "c0"])
        #expect(second.listConnections() == first.listConnections())
        #expect(second.findConnection(id: "k1")?.signedInAt == 77)
        #expect(second.findConnection(id: "k1")?.lastUsedAt == 88)
        #expect(second.findConnection(id: "k1")?.path == .tailnet(peer: "peer-a"))
        #expect(second.findToken(tokenHash: "r1") == first.findToken(tokenHash: "r1"))
        #expect(second.takeCode(codeHash: "code1")?.expiresAt == 500)
        #expect(FileOAuthStore(folder: temporary.folder).takeCode(codeHash: "code1") == nil)
    }

    @Test func anActivatedReplacementSurvivesReload() throws {
        let temporary = try TemporaryFolder()
        defer { temporary.delete() }
        let first = FileOAuthStore(folder: temporary.folder)
        first.saveConnection(OAuthStoreScenario.buildConnection("k1", client: "c1", grant: "old"))
        first.saveToken(OAuthStoreScenario.buildToken("oldRefresh", kind: .refresh, connection: "k1", expiresAt: 800))
        let replacement = OAuthStoreScenario.buildConnection("k1", client: "c1", grant: "new")
        let access = OAuthStoreScenario.buildToken("access", kind: .access, connection: "k1", expiresAt: 900)
        let refresh = OAuthStoreScenario.buildToken("refresh", kind: .refresh, connection: "k1", expiresAt: 990)

        first.activateReplacement(replacement, tokens: [access, refresh])

        let second = FileOAuthStore(folder: temporary.folder)
        #expect(second.listConnections() == [replacement])
        #expect(second.findToken(tokenHash: "oldRefresh") == nil)
        #expect(second.findToken(tokenHash: "access") == access)
        #expect(second.findToken(tokenHash: "refresh") == refresh)
    }

    @Test func undecodableFileIsMovedAsideAndTheStoreStartsEmpty() throws {
        let temporary = try TemporaryFolder()
        defer { temporary.delete() }
        let garbage = Data("not json".utf8)
        try garbage.write(to: temporary.folder.fileUrl(.oauth))

        let store = FileOAuthStore(folder: temporary.folder)
        store.saveClient(OAuthStoreScenario.buildClient("c1", name: "First"))

        #expect(store.canSave)
        #expect(try Data(contentsOf: temporary.folder.fileUrl(.oauthUnreadable)) == garbage)
        #expect(FileOAuthStore(folder: temporary.folder).countClients() == 1)
    }

    @Test func onlyAStoreReadWithoutLossIsWhole() throws {
        let temporary = try TemporaryFolder()
        defer { temporary.delete() }
        let file = temporary.folder.fileUrl(.oauth)
        let first = FileOAuthStore(folder: temporary.folder)
        first.saveConnection(OAuthStoreScenario.buildConnection("k1", client: "c1", grant: "g1"))
        #expect(first.isWhole)
        #expect(FileOAuthStore(folder: temporary.folder).isWhole)

        try setPermissions(0o000, of: file)
        let locked = FileOAuthStore(folder: temporary.folder)
        #expect(!locked.isWhole)
        #expect(locked.listConnections().isEmpty)

        try setPermissions(0o600, of: file)
        #expect(FileOAuthStore(folder: temporary.folder).isWhole)

        let halfWritten = try Data(contentsOf: file).dropLast(20)
        try halfWritten.write(to: file)
        let damaged = FileOAuthStore(folder: temporary.folder)
        #expect(!damaged.isWhole)
        damaged.saveConnection(OAuthStoreScenario.buildConnection("k2", client: "c2", grant: "g2"))
        #expect(!FileOAuthStore(folder: temporary.folder).isWhole)
    }

    private func setPermissions(_ mode: Int, of file: URL) throws {
        try FileManager.default.setAttributes([.posixPermissions: mode], ofItemAtPath: file.path(percentEncoded: false))
    }
}
