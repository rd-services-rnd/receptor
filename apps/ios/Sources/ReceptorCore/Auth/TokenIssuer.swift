import Foundation

final class TokenIssuer: @unchecked Sendable {
    private struct IssuedTokens {
        let reply: AuthReply
        let access: TokenRecord
        let refresh: TokenRecord
        let tokens: RefreshReplay.Reply
    }

    private let store: any OAuthStore
    private let signIns: PendingSignIns
    private let remover: ConnectionRemover
    private let onReplaced: @Sendable (ReplacedSignIn) -> Void
    private let ids: Ids
    private let refreshLock = NSLock()

    init(
        store: any OAuthStore,
        signIns: PendingSignIns,
        remover: ConnectionRemover,
        onReplaced: @escaping @Sendable (ReplacedSignIn) -> Void,
        ids: Ids
    ) {
        self.store = store
        self.signIns = signIns
        self.remover = remover
        self.onReplaced = onReplaced
        self.ids = ids
    }

    func redeem(grant: TokenGrant, clientId: String, resource: String, nowMs: Int64) -> AuthReply {
        switch grant {
        case .refused(let reply):
            return reply
        case .code(let code, let redirectUri, let verifier):
            return redeemCode(code: code, redirectUri: redirectUri, verifier: verifier, clientId: clientId, resource: resource, nowMs: nowMs)
        case .refresh(let token):
            return refreshLock.withLock {
                refreshReply(token: token, clientId: clientId, resource: resource, nowMs: nowMs)
            }
        }
    }

    func endReplayOnFirstUse(access: TokenRecord, usedRefreshHash: String) {
        if let used = store.findToken(tokenHash: usedRefreshHash) {
            store.saveToken(used.with(replay: .some(nil)))
        }
        store.saveToken(access.with(rotatedFromHash: .some(nil)))
    }

    private func redeemCode(
        code: String,
        redirectUri: String?,
        verifier: CodeVerifier,
        clientId: String,
        resource: String,
        nowMs: Int64
    ) -> AuthReply {
        let codeHash = OAuthCrypto.sha256Hex(code)
        let staging = signIns.findStaging(codeHash: codeHash)
        let staged = staging?.stagedReplacement
        guard let record = staged?.code ?? store.takeCode(codeHash: codeHash) else {
            return AuthServer.oauthError(status: 400, error: "invalid_grant", description: TokenErrors.codeInvalid)
        }
        guard Self.isIssuedFor(issuedResource: record.resource, resource: resource) else {
            if staged == nil {
                store.saveCode(record)
            }
            return AuthServer.oauthError(status: 400, error: "invalid_grant", description: TokenErrors.issuedElsewhere)
        }
        staging?.stagedReplacement = nil
        if record.expiresAt < nowMs || record.clientId != clientId {
            return AuthServer.oauthError(status: 400, error: "invalid_grant", description: TokenErrors.codeInvalid)
        }
        if let redirectUri, redirectUri != record.redirectUri {
            return AuthServer.oauthError(status: 400, error: "invalid_grant", description: "redirect_uri does not match")
        }
        let verifierHash: String
        switch verifier {
        case .missing:
            return AuthServer.oauthError(status: 400, error: "invalid_request", description: "Missing code_verifier")
        case .challenge(let hash):
            verifierHash = hash
        }
        guard OAuthCrypto.secretEquals(verifierHash, record.codeChallenge) else {
            if staged == nil {
                remover.remove(id: record.connectionId)
            }
            return AuthServer.oauthError(status: 400, error: "invalid_grant", description: TokenErrors.pkceFailed)
        }
        guard let connection = store.findConnection(id: record.connectionId) else {
            return AuthServer.oauthError(status: 400, error: "invalid_grant", description: TokenErrors.connectionRevoked)
        }
        if let staged {
            return activate(staged, over: connection, resource: resource, nowMs: nowMs)
        }
        let issued = issueTokens(connection: connection, resource: resource, nowMs: nowMs)
        store.markSignedIn(id: connection.id, atMs: nowMs)
        return issued.reply
    }

    private func activate(_ staged: StagedReplacement, over current: Connection, resource: String, nowMs: Int64) -> AuthReply {
        guard current.grant == staged.replacedGrant else {
            return AuthServer.oauthError(status: 400, error: "invalid_grant", description: TokenErrors.connectionRevoked)
        }
        let replacement = staged.connection.with(
            lastUsedAt: current.lastUsedAt,
            signedInAt: .some(nowMs),
            name: current.name
        )
        let issued = buildTokens(connection: replacement, resource: resource, nowMs: nowMs)
        store.activateReplacement(replacement, tokens: [issued.access, issued.refresh])
        onReplaced(.build(old: current, new: replacement))
        return issued.reply
    }

    private func refreshReply(token: String, clientId: String, resource: String, nowMs: Int64) -> AuthReply {
        guard let record = store.findToken(tokenHash: OAuthCrypto.sha256Hex(token)) else {
            return AuthServer.oauthError(status: 400, error: "invalid_grant", description: TokenErrors.refreshInvalid)
        }
        guard let connection = store.findConnection(id: record.connectionId) else {
            return AuthServer.oauthError(status: 400, error: "invalid_grant", description: TokenErrors.connectionRevoked)
        }
        if connection.clientId != clientId {
            return AuthServer.oauthError(status: 400, error: "invalid_grant", description: TokenErrors.refreshInvalid)
        }
        if !Self.isIssuedFor(issuedResource: record.resource, resource: resource) {
            return AuthServer.oauthError(status: 400, error: "invalid_grant", description: TokenErrors.issuedElsewhere)
        }
        if record.kind == .usedRefresh {
            return replayReply(used: record, usedToken: token, connection: connection, nowMs: nowMs)
        }
        if record.kind != .refresh || record.expiresAt < nowMs {
            return AuthServer.oauthError(status: 400, error: "invalid_grant", description: TokenErrors.refreshInvalidOrExpired)
        }
        let issued = issueTokens(
            connection: connection,
            resource: resource,
            nowMs: nowMs,
            rotatedFromHash: record.tokenHash
        )
        guard let replay = try? RefreshReplay.seal(
            usedRefreshToken: token,
            successorAccessHash: issued.access.tokenHash,
            successorRefreshHash: issued.refresh.tokenHash,
            reply: issued.tokens
        ) else {
            return AuthServer.oauthError(status: 500, error: "server_error", description: "Could not seal refresh reply")
        }
        store.markRefreshUsed(tokenHash: record.tokenHash, replay: replay)
        return issued.reply
    }

    private func replayReply(
        used: TokenRecord,
        usedToken: String,
        connection: Connection,
        nowMs: Int64
    ) -> AuthReply {
        guard let replay = used.replay else {
            return revokeForReuse(connection)
        }
        guard store.findToken(tokenHash: replay.successorRefreshHash)?.kind == .refresh else {
            return revokeForReuse(connection)
        }
        guard let tokens = replay.open(usedRefreshToken: usedToken) else {
            return revokeForReuse(connection)
        }
        let accessExpiresAt = store.findToken(tokenHash: replay.successorAccessHash)?.expiresAt ?? nowMs
        let expiresInSeconds = max(0, (accessExpiresAt - nowMs) / 1000)
        return buildTokenReply(tokens: tokens, expiresInSeconds: expiresInSeconds, connection: connection)
    }

    private func revokeForReuse(_ connection: Connection) -> AuthReply {
        remover.remove(id: connection.id)
        return AuthServer.oauthError(status: 400, error: "invalid_grant", description: TokenErrors.refreshReused)
    }

    private func issueTokens(
        connection: Connection,
        resource: String,
        nowMs: Int64,
        rotatedFromHash: String? = nil
    ) -> IssuedTokens {
        let issued = buildTokens(connection: connection, resource: resource, nowMs: nowMs, rotatedFromHash: rotatedFromHash)
        store.saveToken(issued.access)
        store.saveToken(issued.refresh)
        return issued
    }

    private func buildTokens(
        connection: Connection,
        resource: String,
        nowMs: Int64,
        rotatedFromHash: String? = nil
    ) -> IssuedTokens {
        let tokens = RefreshReplay.Reply(accessToken: ids.token(), refreshToken: ids.token())
        return IssuedTokens(
            reply: buildTokenReply(tokens: tokens, expiresInSeconds: AuthServer.accessTtlMs / 1000, connection: connection),
            access: TokenRecord(
                tokenHash: OAuthCrypto.sha256Hex(tokens.accessToken),
                kind: .access,
                connectionId: connection.id,
                resource: resource,
                expiresAt: nowMs + AuthServer.accessTtlMs,
                rotatedFromHash: rotatedFromHash
            ),
            refresh: TokenRecord(
                tokenHash: OAuthCrypto.sha256Hex(tokens.refreshToken),
                kind: .refresh,
                connectionId: connection.id,
                resource: resource,
                expiresAt: nowMs + AuthServer.refreshTtlMs
            ),
            tokens: tokens
        )
    }

    private func buildTokenReply(tokens: RefreshReplay.Reply, expiresInSeconds: Int64, connection: Connection) -> AuthReply {
        AuthReply(
            status: 200,
            body: [
                "access_token": .string(tokens.accessToken),
                "token_type": .string("Bearer"),
                "expires_in": .int(expiresInSeconds),
                "refresh_token": .string(tokens.refreshToken),
            ],
            connectionRef: connection.hostedRef?.value
        )
    }

    private static func isIssuedFor(issuedResource: String?, resource: String) -> Bool {
        guard let issuedResource else {
            return false
        }
        return AuthServer.sameResource(issuedResource, resource)
    }
}
