import Foundation
import ReceptorCore

struct OAuthStoreState: Codable, Sendable, Equatable {
    private(set) var clients: [OAuthClient] = []
    private(set) var connections: [Connection] = []
    private(set) var codesByHash: [String: AuthCode] = [:]
    private(set) var tokensByHash: [String: TokenRecord] = [:]

    mutating func saveClient(_ client: OAuthClient) {
        if let index = clients.firstIndex(where: { $0.clientId == client.clientId }) {
            clients[index] = client
        } else {
            clients.append(client)
        }
    }

    func findClient(clientId: String) -> OAuthClient? {
        clients.first { $0.clientId == clientId }
    }

    mutating func deleteClient(clientId: String) {
        clients.removeAll { $0.clientId == clientId }
    }

    mutating func saveConnection(_ connection: Connection) {
        if let index = connections.firstIndex(where: { $0.id == connection.id }) {
            connections[index] = connection
        } else {
            connections.append(connection)
        }
    }

    mutating func activateReplacement(_ connection: Connection, tokens: [TokenRecord]) {
        deleteCodesAndTokens(connectionId: connection.id)
        saveConnection(connection)
        for token in tokens {
            saveToken(token)
        }
    }

    func findConnection(id: String) -> Connection? {
        connections.first { $0.id == id }
    }

    func findConnectionByGrant(_ grant: String) -> Connection? {
        connections.first { $0.grant == grant }
    }

    mutating func touchConnection(id: String, atMs: Int64) {
        guard let existing = findConnection(id: id) else {
            return
        }
        saveConnection(Self.buildConnection(existing, lastUsedAt: atMs, signedInAt: existing.signedInAt))
    }

    mutating func markSignedIn(id: String, atMs: Int64) {
        guard let existing = findConnection(id: id), existing.signedInAt == nil else {
            return
        }
        saveConnection(Self.buildConnection(existing, lastUsedAt: existing.lastUsedAt, signedInAt: atMs))
    }

    mutating func deleteConnection(id: String) {
        connections.removeAll { $0.id == id }
        deleteCodesAndTokens(connectionId: id)
    }

    mutating func deleteCodesAndTokens(connectionId: String) {
        codesByHash = codesByHash.filter { $0.value.connectionId != connectionId }
        tokensByHash = tokensByHash.filter { $0.value.connectionId != connectionId }
    }

    mutating func saveCode(_ code: AuthCode) {
        codesByHash[code.codeHash] = code
    }

    mutating func takeCode(codeHash: String) -> AuthCode? {
        codesByHash.removeValue(forKey: codeHash)
    }

    mutating func saveToken(_ token: TokenRecord) {
        tokensByHash[token.tokenHash] = token
    }

    func findToken(tokenHash: String) -> TokenRecord? {
        tokensByHash[tokenHash]
    }

    mutating func markRefreshUsed(tokenHash: String, replay: RefreshReplay) {
        guard let existing = tokensByHash[tokenHash] else {
            return
        }
        tokensByHash[tokenHash] = TokenRecord(
            tokenHash: existing.tokenHash,
            kind: .usedRefresh,
            connectionId: existing.connectionId,
            resource: existing.resource,
            expiresAt: existing.expiresAt,
            replay: replay,
            rotatedFromHash: existing.rotatedFromHash
        )
    }

    mutating func deleteExpired(nowMs: Int64) {
        codesByHash = codesByHash.filter { $0.value.expiresAt >= nowMs }
        tokensByHash = tokensByHash.filter { $0.value.expiresAt >= nowMs }
    }

    func hasCodeOrUnusedRefreshToken(connectionId: String, nowMs: Int64) -> Bool {
        let hasCode = codesByHash.values.contains { $0.connectionId == connectionId && $0.expiresAt >= nowMs }
        if hasCode {
            return true
        }
        return !listUnusedRefreshTokens(connectionId: connectionId, nowMs: nowMs).isEmpty
    }

    func findUnusedRefreshTokenExpiresAt(connectionId: String, nowMs: Int64) -> Int64? {
        listUnusedRefreshTokens(connectionId: connectionId, nowMs: nowMs).map(\.expiresAt).max()
    }

    private func listUnusedRefreshTokens(connectionId: String, nowMs: Int64) -> [TokenRecord] {
        tokensByHash.values.filter {
            $0.connectionId == connectionId && $0.kind == .refresh && $0.expiresAt >= nowMs
        }
    }

    private static func buildConnection(_ existing: Connection, lastUsedAt: Int64, signedInAt: Int64?) -> Connection {
        Connection(
            id: existing.id,
            clientId: existing.clientId,
            clientName: existing.clientName,
            redirectUri: existing.redirectUri,
            grant: existing.grant,
            createdAt: existing.createdAt,
            lastUsedAt: lastUsedAt,
            signedInAt: signedInAt,
            name: existing.name,
            via: existing.via,
            path: existing.path
        )
    }
}
