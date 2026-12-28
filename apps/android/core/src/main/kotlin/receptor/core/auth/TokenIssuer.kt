package receptor.core.auth

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.FailureRecorder
import receptor.core.history.History
import receptor.core.history.HistoryEvent
import receptor.core.Ids
import receptor.core.secretEquals
import receptor.core.sha256Hex

internal class TokenIssuer(
    private val store: OAuthStore,
    private val ids: Ids,
    private val signIns: PendingSignIns,
    private val recordInputFailure: FailureRecorder,
    private val history: History = History.None,
) {

    private val refreshLock = Any()

    fun redeem(grant: TokenGrant, clientId: String, resource: String, now: Long): AuthReply = when (grant) {
        is TokenGrant.Refused -> grant.reply
        is TokenGrant.Code -> redeemCode(grant, clientId, resource, now)
        is TokenGrant.Refresh -> {
            history.record { HistoryEvent.SignInRenewal(it, HistoryEvent.Renewal.STARTED) }
            var renewal = HistoryEvent.Renewal.INTERRUPTED
            try {
                synchronized(refreshLock) { refreshReply(grant, clientId, resource, now) }.also {
                    renewal = if (it.status == 200) HistoryEvent.Renewal.FINISHED else HistoryEvent.Renewal.REFUSED
                }
            } finally {
                history.record { HistoryEvent.SignInRenewal(it, renewal) }
            }
        }
    }

    private fun redeemCode(grant: TokenGrant.Code, clientId: String, resource: String, now: Long): AuthReply {
        val hash = sha256Hex(grant.code)
        val decision = signIns.findReplacement(hash)
        val staged = decision?.replacement
        val record = staged?.code ?: store.takeCode(hash)
            ?: return AuthServer.oauthError(400, "invalid_grant", TokenErrors.CODE_INVALID)
        if (!isIssuedFor(record.resource, resource)) {
            if (staged == null) store.putCode(record)
            return AuthServer.oauthError(400, "invalid_grant", TokenErrors.ISSUED_ELSEWHERE)
        }
        decision?.replacement = null
        if (record.expiresAt < now || record.clientId != clientId) {
            return AuthServer.oauthError(400, "invalid_grant", TokenErrors.CODE_INVALID)
        }
        if (grant.redirectUri != null && grant.redirectUri != record.redirectUri) {
            return AuthServer.oauthError(400, "invalid_grant", "redirect_uri does not match")
        }
        val verifier = when (val parsed = grant.verifier) {
            CodeVerifier.Missing -> return AuthServer.oauthError(400, "invalid_request", "Missing code_verifier")
            is CodeVerifier.Challenge -> parsed.hash
        }
        if (!secretEquals(verifier, record.codeChallenge)) {
            return AuthServer.oauthError(400, "invalid_grant", "PKCE verification failed")
        }
        val connection = store.connection(record.connectionId)
            ?: return AuthServer.oauthError(400, "invalid_grant", TokenErrors.CONNECTION_REVOKED)
        if (staged != null) {
            if (connection.grant != staged.grant) return AuthServer.oauthError(400, "invalid_grant", TokenErrors.CONNECTION_REVOKED)
            val replacement = staged.connection.copy(name = connection.name, lastUsedAt = connection.lastUsedAt)
            return store.activateReplacement(replacement) { finishSignIn(replacement, resource, now) }
        }
        return finishSignIn(connection, resource, now)
    }

    private fun finishSignIn(connection: Connection, resource: String, now: Long): AuthReply {
        val issued = issueTokens(connection, resource, now)
        store.markSignedIn(connection.id, now)
        return issued.reply
    }

    private fun refreshReply(grant: TokenGrant.Refresh, clientId: String, resource: String, now: Long): AuthReply {
        val record = store.token(sha256Hex(grant.token))
            ?: return AuthServer.oauthError(400, "invalid_grant", TokenErrors.REFRESH_INVALID)
        val connection = store.connection(record.connectionId)
            ?: return AuthServer.oauthError(400, "invalid_grant", TokenErrors.CONNECTION_REVOKED)
        if (connection.clientId != clientId) return AuthServer.oauthError(400, "invalid_grant", TokenErrors.REFRESH_INVALID)
        if (!isIssuedFor(record.resource, resource)) return AuthServer.oauthError(400, "invalid_grant", TokenErrors.ISSUED_ELSEWHERE)
        if (record.expiresAt < now) return AuthServer.oauthError(400, "invalid_grant", TokenErrors.REFRESH_INVALID_OR_EXPIRED)
        if (record.kind == TokenRecord.Kind.USED_REFRESH) return replayReply(record, grant.token, connection, now)
        if (record.kind != TokenRecord.Kind.REFRESH) return AuthServer.oauthError(400, "invalid_grant", TokenErrors.REFRESH_INVALID_OR_EXPIRED)
        val issued = issueTokens(connection, resource, now, rotatedFromHash = record.tokenHash)
        store.markRefreshUsed(record.tokenHash, RefreshReplay.seal(grant.token, issued.accessHash, issued.refreshHash, issued.tokens))
        return issued.reply
    }

    private fun replayReply(used: TokenRecord, usedToken: String, connection: Connection, now: Long): AuthReply {
        val replay = used.replay ?: return revokeForReuse(connection)
        if (store.token(replay.successorRefreshHash)?.kind != TokenRecord.Kind.REFRESH) return revokeForReuse(connection)
        val tokens = replay.open(usedToken, recordInputFailure) ?: return revokeForReuse(connection)
        val accessExpiresAt = store.token(replay.successorAccessHash)?.expiresAt ?: now
        return buildTokenReply(connection.hostedRef(), tokens, ((accessExpiresAt - now) / 1000).coerceAtLeast(0))
    }

    fun endReplayOnFirstUse(access: TokenRecord, usedRefreshHash: String) {
        store.token(usedRefreshHash)?.let { store.putToken(it.copy(replay = null)) }
        store.putToken(access.copy(rotatedFromHash = null))
    }

    private fun revokeForReuse(connection: Connection): AuthReply {
        store.deleteConnection(connection.id)
        return AuthServer.oauthError(400, "invalid_grant", TokenErrors.REFRESH_REUSED)
    }

    private fun issueTokens(connection: Connection, resource: String, now: Long, rotatedFromHash: String? = null): IssuedTokens {
        val tokens = RefreshReplay.Reply(ids.token(), ids.token())
        val accessHash = sha256Hex(tokens.accessToken)
        val refreshHash = sha256Hex(tokens.refreshToken)
        store.putToken(TokenRecord(accessHash, TokenRecord.Kind.ACCESS, connection.id, resource, now + AuthServer.ACCESS_TTL_MS, rotatedFromHash = rotatedFromHash))
        store.putToken(TokenRecord(refreshHash, TokenRecord.Kind.REFRESH, connection.id, resource, now + AuthServer.REFRESH_TTL_MS))
        return IssuedTokens(buildTokenReply(connection.hostedRef(), tokens, AuthServer.ACCESS_TTL_MS / 1000), accessHash, refreshHash, tokens)
    }

    private fun buildTokenReply(connectionId: String, tokens: RefreshReplay.Reply, expiresInSeconds: Long) = AuthReply(200, buildJsonObject {
        put("access_token", tokens.accessToken)
        put("token_type", "Bearer")
        put("expires_in", expiresInSeconds)
        put("refresh_token", tokens.refreshToken)
    }, connectionId)

    private companion object {
        fun isIssuedFor(issuedResource: String?, resource: String) =
            issuedResource != null && AuthServer.sameResource(issuedResource, resource)
    }
}
