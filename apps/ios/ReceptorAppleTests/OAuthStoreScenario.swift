import Foundation
import ReceptorCore

struct OAuthStoreScenarioResult: Equatable {
    var clients: [OAuthClient] = []
    var clientCount = 0
    var connections: [Connection] = []
    var connectionByGrant: Connection?
    var takenCode: AuthCode?
    var secondTake: AuthCode?
    var usedToken: TokenRecord?
    var hasCodeOrRefresh: [Bool] = []
    var refreshExpiresAt: [Int64?] = []
    var tokenAfterExpiry: TokenRecord?
    var tokenAfterDelete: TokenRecord?
}

enum OAuthStoreScenario {
    static let replay = RefreshReplay(successorAccessHash: "sa", successorRefreshHash: "sr", sealedReply: "sealed")

    static func buildClient(_ id: String, name: String) -> OAuthClient {
        OAuthClient(clientId: id, clientName: name, redirectUris: ["https://agent.example/cb"], createdAt: 10)
    }

    static func buildConnection(_ id: String, client: String, grant: String) -> Connection {
        Connection(
            id: id,
            clientId: client,
            clientName: "Agent \(client)",
            redirectUri: "https://agent.example/cb",
            grant: grant,
            createdAt: 20,
            lastUsedAt: 20,
            via: "relay",
            path: .tailnet(peer: "peer-a")
        )
    }

    static func buildCode(_ hash: String, connection: String, expiresAt: Int64) -> AuthCode {
        AuthCode(
            codeHash: hash,
            connectionId: connection,
            clientId: "c1",
            redirectUri: "https://agent.example/cb",
            codeChallenge: "challenge",
            resource: nil,
            expiresAt: expiresAt
        )
    }

    static func buildToken(_ hash: String, kind: TokenRecord.Kind, connection: String, expiresAt: Int64) -> TokenRecord {
        TokenRecord(tokenHash: hash, kind: kind, connectionId: connection, resource: "https://phone/mcp", expiresAt: expiresAt)
    }

    static func run(on store: any OAuthStore) -> OAuthStoreScenarioResult {
        var result = OAuthStoreScenarioResult()
        store.saveClient(buildClient("c1", name: "First"))
        store.saveClient(buildClient("c2", name: "Second"))
        store.saveClient(buildClient("c1", name: "First renamed"))
        store.saveClient(buildClient("c3", name: "Third"))
        store.deleteClient(clientId: "c2")
        result.clients = store.listClients()
        result.clientCount = store.countClients()

        store.createSignIn(
            connection: buildConnection("k1", client: "c1", grant: "g1"),
            code: buildCode("code1", connection: "k1", expiresAt: 500)
        )
        store.saveConnection(buildConnection("k2", client: "c3", grant: "g2"))
        store.touchConnection(id: "k1", atMs: 300)
        store.touchConnection(id: "missing", atMs: 300)
        store.markSignedIn(id: "k1", atMs: 310)
        store.markSignedIn(id: "k1", atMs: 999)
        result.connectionByGrant = store.findConnectionByGrant("g2")

        result.hasCodeOrRefresh.append(store.hasCodeOrUnusedRefreshToken(connectionId: "k1", nowMs: 400))
        result.takenCode = store.takeCode(codeHash: "code1")
        result.secondTake = store.takeCode(codeHash: "code1")
        result.hasCodeOrRefresh.append(store.hasCodeOrUnusedRefreshToken(connectionId: "k1", nowMs: 400))

        store.saveToken(buildToken("r1", kind: .refresh, connection: "k1", expiresAt: 800))
        store.saveToken(buildToken("r2", kind: .refresh, connection: "k1", expiresAt: 900))
        store.saveToken(buildToken("a1", kind: .access, connection: "k1", expiresAt: 450))
        store.saveToken(buildToken("r3", kind: .refresh, connection: "k2", expiresAt: 700))
        result.refreshExpiresAt.append(store.findUnusedRefreshTokenExpiresAt(connectionId: "k1", nowMs: 400))
        store.markRefreshUsed(tokenHash: "r2", replay: replay)
        store.markRefreshUsed(tokenHash: "missing", replay: replay)
        result.usedToken = store.findToken(tokenHash: "r2")
        result.refreshExpiresAt.append(store.findUnusedRefreshTokenExpiresAt(connectionId: "k1", nowMs: 400))
        result.refreshExpiresAt.append(store.findUnusedRefreshTokenExpiresAt(connectionId: "k1", nowMs: 850))
        result.hasCodeOrRefresh.append(store.hasCodeOrUnusedRefreshToken(connectionId: "k1", nowMs: 850))

        store.deleteExpired(nowMs: 460)
        result.tokenAfterExpiry = store.findToken(tokenHash: "a1")

        store.activateReplacement(
            buildConnection("k2", client: "c3", grant: "g2b"),
            tokens: [buildToken("r4", kind: .refresh, connection: "k2", expiresAt: 990)]
        )
        result.tokenAfterDelete = store.findToken(tokenHash: "r3")
        store.deleteConnection(id: "k1")
        result.hasCodeOrRefresh.append(store.hasCodeOrUnusedRefreshToken(connectionId: "k1", nowMs: 400))
        result.hasCodeOrRefresh.append(store.hasCodeOrUnusedRefreshToken(connectionId: "k2", nowMs: 400))
        result.connections = store.listConnections()
        return result
    }
}
