import Foundation

public protocol OAuthStore: Sendable {
    func saveClient(_ client: OAuthClient)
    func findClient(clientId: String) -> OAuthClient?
    func countClients() -> Int
    func listClients() -> [OAuthClient]
    func deleteClient(clientId: String)

    func saveConnection(_ connection: Connection)
    func createSignIn(connection: Connection, code: AuthCode)
    func activateReplacement(_ connection: Connection, tokens: [TokenRecord])

    func findConnection(id: String) -> Connection?
    func findConnectionByGrant(_ grant: String) -> Connection?
    func listConnections() -> [Connection]
    func touchConnection(id: String, atMs: Int64)
    func markSignedIn(id: String, atMs: Int64)

    func deleteConnection(id: String)
    func deleteCodesAndTokens(connectionId: String)

    func saveCode(_ code: AuthCode)
    func takeCode(codeHash: String) -> AuthCode?

    func saveToken(_ token: TokenRecord)
    func findToken(tokenHash: String) -> TokenRecord?
    func markRefreshUsed(tokenHash: String, replay: RefreshReplay)
    func deleteExpired(nowMs: Int64)

    func hasCodeOrUnusedRefreshToken(connectionId: String, nowMs: Int64) -> Bool
    func findUnusedRefreshTokenExpiresAt(connectionId: String, nowMs: Int64) -> Int64?
}

public extension OAuthStore {
    func createSignIn(connection: Connection, code: AuthCode) {
        saveConnection(connection)
        saveCode(code)
    }
}

public protocol Authority: Sendable {
    func findRegistrationRefusal() async -> AuthReply?

    func register(metadata: [String: JsonValue]) async -> AuthReply

    func authorize(
        params: [String: String],
        clientMetadata: [String: JsonValue]?,
        issuer: String,
        resource: String,
        source: SignInSource,
        approval: NamedApproval?
    ) async -> AuthorizeReply

    func poll(pendingId: String) async -> AuthorizeReply

    func token(
        form: [String: String],
        basic: (String, String)?,
        resource: String
    ) async -> AuthReply

    func check(accessToken: String, resource: String) async -> Principal?

    func available() async -> Bool
}

public extension Authority {
    func available() async -> Bool {
        true
    }
}

public final class InMemoryOAuthStore: OAuthStore, @unchecked Sendable {
    private let lock = NSLock()
    private var clientsById: [String: OAuthClient] = [:]
    private var clientOrder: [String] = []
    private var connectionsById: [String: Connection] = [:]
    private var connectionOrder: [String] = []
    private var codesByHash: [String: AuthCode] = [:]
    private var tokensByHash: [String: TokenRecord] = [:]

    public init() {}

    public func saveClient(_ client: OAuthClient) {
        lock.withLock {
            if clientsById[client.clientId] == nil {
                clientOrder.append(client.clientId)
            }
            clientsById[client.clientId] = client
        }
    }

    public func findClient(clientId: String) -> OAuthClient? {
        lock.withLock { clientsById[clientId] }
    }

    public func countClients() -> Int {
        lock.withLock { clientsById.count }
    }

    public func listClients() -> [OAuthClient] {
        lock.withLock { clientOrder.compactMap { clientsById[$0] } }
    }

    public func deleteClient(clientId: String) {
        lock.withLock {
            clientsById.removeValue(forKey: clientId)
            clientOrder.removeAll { $0 == clientId }
        }
    }

    public func saveConnection(_ connection: Connection) {
        lock.withLock {
            if connectionsById[connection.id] == nil {
                connectionOrder.append(connection.id)
            }
            connectionsById[connection.id] = connection
        }
    }

    public func activateReplacement(_ connection: Connection, tokens: [TokenRecord]) {
        lock.withLock {
            removeCodesAndTokensLocked(connectionId: connection.id)
            connectionsById[connection.id] = connection
            for token in tokens {
                tokensByHash[token.tokenHash] = token
            }
        }
    }

    public func findConnection(id: String) -> Connection? {
        lock.withLock { connectionsById[id] }
    }

    public func findConnectionByGrant(_ grant: String) -> Connection? {
        lock.withLock {
            connectionOrder.compactMap { connectionsById[$0] }.first { $0.grant == grant }
        }
    }

    public func listConnections() -> [Connection] {
        lock.withLock { connectionOrder.compactMap { connectionsById[$0] } }
    }

    public func touchConnection(id: String, atMs: Int64) {
        lock.withLock {
            guard let existing = connectionsById[id] else {
                return
            }
            connectionsById[id] = existing.with(lastUsedAt: atMs)
        }
    }

    public func markSignedIn(id: String, atMs: Int64) {
        lock.withLock {
            guard let existing = connectionsById[id], existing.signedInAt == nil else {
                return
            }
            connectionsById[id] = existing.with(signedInAt: .some(atMs))
        }
    }

    public func deleteConnection(id: String) {
        lock.withLock {
            connectionsById.removeValue(forKey: id)
            connectionOrder.removeAll { $0 == id }
            removeCodesAndTokensLocked(connectionId: id)
        }
    }

    public func deleteCodesAndTokens(connectionId: String) {
        lock.withLock {
            removeCodesAndTokensLocked(connectionId: connectionId)
        }
    }

    public func saveCode(_ code: AuthCode) {
        lock.withLock { codesByHash[code.codeHash] = code }
    }

    public func takeCode(codeHash: String) -> AuthCode? {
        lock.withLock { codesByHash.removeValue(forKey: codeHash) }
    }

    public func saveToken(_ token: TokenRecord) {
        lock.withLock { tokensByHash[token.tokenHash] = token }
    }

    public func findToken(tokenHash: String) -> TokenRecord? {
        lock.withLock { tokensByHash[tokenHash] }
    }

    public func markRefreshUsed(tokenHash: String, replay: RefreshReplay) {
        lock.withLock {
            guard let existing = tokensByHash[tokenHash] else {
                return
            }
            tokensByHash[tokenHash] = existing.with(kind: .usedRefresh, replay: .some(replay))
        }
    }

    public func deleteExpired(nowMs: Int64) {
        lock.withLock {
            codesByHash = codesByHash.filter { $0.value.expiresAt >= nowMs }
            tokensByHash = tokensByHash.filter { $0.value.expiresAt >= nowMs }
        }
    }

    public func hasCodeOrUnusedRefreshToken(connectionId: String, nowMs: Int64) -> Bool {
        lock.withLock {
            let hasCode = codesByHash.values.contains { $0.connectionId == connectionId && $0.expiresAt >= nowMs }
            if hasCode {
                return true
            }
            return !listUnusedRefreshTokensLocked(connectionId: connectionId, nowMs: nowMs).isEmpty
        }
    }

    public func findUnusedRefreshTokenExpiresAt(connectionId: String, nowMs: Int64) -> Int64? {
        lock.withLock {
            listUnusedRefreshTokensLocked(connectionId: connectionId, nowMs: nowMs)
                .map(\.expiresAt)
                .max()
        }
    }

    private func removeCodesAndTokensLocked(connectionId: String) {
        codesByHash = codesByHash.filter { $0.value.connectionId != connectionId }
        tokensByHash = tokensByHash.filter { $0.value.connectionId != connectionId }
    }

    private func listUnusedRefreshTokensLocked(connectionId: String, nowMs: Int64) -> [TokenRecord] {
        tokensByHash.values.filter {
            $0.connectionId == connectionId && $0.kind == .refresh && $0.expiresAt >= nowMs
        }
    }
}
