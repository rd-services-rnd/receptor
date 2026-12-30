import Foundation
import ReceptorCore

final class FileOAuthStore: OAuthStore, @unchecked Sendable {
    private enum StoredFile {
        case absent
        case read(OAuthStoreState)
        case undecodable
        case unreadable
    }

    let canSave: Bool
    let isWhole: Bool
    private let fileUrl: URL
    private let lock = NSLock()
    private var state = OAuthStoreState()

    init(folder: StorageFolder) {
        fileUrl = folder.fileUrl(.oauth)
        switch Self.findStoredFile(at: fileUrl) {
        case .absent:
            canSave = true
        case .read(let stored):
            canSave = true
            state = stored
        case .undecodable:
            canSave = Self.moveAside(fileUrl, to: folder.fileUrl(.oauthUnreadable))
        case .unreadable:
            canSave = false
        }
        isWhole = canSave && !FileManager.default.fileExists(atPath: folder.fileUrl(.oauthUnreadable).path(percentEncoded: false))
    }

    func saveClient(_ client: OAuthClient) {
        update { $0.saveClient(client) }
    }

    func findClient(clientId: String) -> OAuthClient? {
        lock.withLock { state.findClient(clientId: clientId) }
    }

    func countClients() -> Int {
        lock.withLock { state.clients.count }
    }

    func listClients() -> [OAuthClient] {
        lock.withLock { state.clients }
    }

    func deleteClient(clientId: String) {
        update { $0.deleteClient(clientId: clientId) }
    }

    func saveConnection(_ connection: Connection) {
        update { $0.saveConnection(connection) }
    }

    func activateReplacement(_ connection: Connection, tokens: [TokenRecord]) {
        update { $0.activateReplacement(connection, tokens: tokens) }
    }

    func findConnection(id: String) -> Connection? {
        lock.withLock { state.findConnection(id: id) }
    }

    func findConnectionByGrant(_ grant: String) -> Connection? {
        lock.withLock { state.findConnectionByGrant(grant) }
    }

    func listConnections() -> [Connection] {
        lock.withLock { state.connections }
    }

    func touchConnection(id: String, atMs: Int64) {
        update { $0.touchConnection(id: id, atMs: atMs) }
    }

    func markSignedIn(id: String, atMs: Int64) {
        update { $0.markSignedIn(id: id, atMs: atMs) }
    }

    func deleteConnection(id: String) {
        update { $0.deleteConnection(id: id) }
    }

    func deleteCodesAndTokens(connectionId: String) {
        update { $0.deleteCodesAndTokens(connectionId: connectionId) }
    }

    func saveCode(_ code: AuthCode) {
        update { $0.saveCode(code) }
    }

    func takeCode(codeHash: String) -> AuthCode? {
        update { $0.takeCode(codeHash: codeHash) }
    }

    func saveToken(_ token: TokenRecord) {
        update { $0.saveToken(token) }
    }

    func findToken(tokenHash: String) -> TokenRecord? {
        lock.withLock { state.findToken(tokenHash: tokenHash) }
    }

    func markRefreshUsed(tokenHash: String, replay: RefreshReplay) {
        update { $0.markRefreshUsed(tokenHash: tokenHash, replay: replay) }
    }

    func deleteExpired(nowMs: Int64) {
        update { $0.deleteExpired(nowMs: nowMs) }
    }

    func hasCodeOrUnusedRefreshToken(connectionId: String, nowMs: Int64) -> Bool {
        lock.withLock { state.hasCodeOrUnusedRefreshToken(connectionId: connectionId, nowMs: nowMs) }
    }

    func findUnusedRefreshTokenExpiresAt(connectionId: String, nowMs: Int64) -> Int64? {
        lock.withLock { state.findUnusedRefreshTokenExpiresAt(connectionId: connectionId, nowMs: nowMs) }
    }

    private func update<Result>(_ change: (inout OAuthStoreState) -> Result) -> Result {
        lock.withLock {
            let before = state
            let result = change(&state)
            if state != before {
                saveFile()
            }
            return result
        }
    }

    private func saveFile() {
        guard canSave else {
            AppLog.record(.oauthWriteRefusedUnreadFile)
            return
        }
        do {
            let data = try JSONEncoder().encode(state)
            try data.write(to: fileUrl, options: [.atomic, StorageNames.dataWriteProtection])
        } catch {
            AppLog.record(.oauthWriteFailed)
        }
    }

    private static func moveAside(_ fileUrl: URL, to asideUrl: URL) -> Bool {
        let fileManager = FileManager.default
        guard !fileManager.fileExists(atPath: asideUrl.path(percentEncoded: false)) else {
            AppLog.record(.oauthMoveAsideFailed)
            return false
        }
        do {
            try fileManager.moveItem(at: fileUrl, to: asideUrl)
            AppLog.record(.oauthUnreadableMovedAside)
            return true
        } catch {
            AppLog.record(.oauthMoveAsideFailed)
            return false
        }
    }

    private static func findStoredFile(at fileUrl: URL) -> StoredFile {
        guard FileManager.default.fileExists(atPath: fileUrl.path(percentEncoded: false)) else {
            return .absent
        }
        let data: Data
        do {
            data = try Data(contentsOf: fileUrl)
        } catch {
            AppLog.record(.oauthReadFailed)
            return .unreadable
        }
        do {
            return .read(try JSONDecoder().decode(OAuthStoreState.self, from: data))
        } catch {
            AppLog.record(.oauthUndecodable)
            return .undecodable
        }
    }
}
