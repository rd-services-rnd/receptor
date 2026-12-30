package receptor.core.auth

class MemoryOAuthStore : OAuthStore {
    private val clients = LinkedHashMap<String, OAuthClient>()
    private val connections = LinkedHashMap<String, Connection>()
    private val codes = HashMap<String, AuthCode>()
    private val tokens = HashMap<String, TokenRecord>()

    @Synchronized override fun putClient(client: OAuthClient) { clients[client.clientId] = client }
    @Synchronized override fun client(clientId: String) = clients[clientId]
    @Synchronized override fun clientCount() = clients.size
    @Synchronized override fun clients() = clients.values.toList()
    @Synchronized override fun deleteClient(clientId: String) { clients.remove(clientId) }

    @Synchronized override fun putConnection(connection: Connection) { connections[connection.id] = connection }
    @Synchronized override fun connection(id: String) = connections[id]
    @Synchronized override fun connectionByGrant(grant: String) = connections.values.firstOrNull { it.grant == grant }
    @Synchronized override fun connections() = connections.values.toList()

    @Synchronized override fun touchConnection(id: String, at: Long) {
        connections[id]?.let { connections[id] = it.copy(lastUsedAt = at) }
    }

    @Synchronized override fun markSignedIn(id: String, at: Long) {
        connections[id]?.let { if (it.signedInAt == null) connections[id] = it.copy(signedInAt = at) }
    }

    @Synchronized override fun markCollected(id: String, at: Long) {
        connections[id]?.let { if (it.collectedAt == null) connections[id] = it.copy(collectedAt = at) }
    }

    @Synchronized override fun deleteConnection(id: String) {
        connections.remove(id)
        deleteCodesAndTokens(id)
    }

    @Synchronized override fun deleteCodesAndTokens(connectionId: String) {
        codes.values.removeAll { it.connectionId == connectionId }
        tokens.values.removeAll { it.connectionId == connectionId }
    }

    @Synchronized override fun putCode(code: AuthCode) { codes[code.codeHash] = code }
    @Synchronized override fun takeCode(codeHash: String) = codes.remove(codeHash)

    @Synchronized override fun putToken(token: TokenRecord) { tokens[token.tokenHash] = token }
    @Synchronized override fun token(tokenHash: String) = tokens[tokenHash]

    @Synchronized override fun markRefreshUsed(tokenHash: String, replay: RefreshReplay) {
        tokens[tokenHash]?.let { tokens[tokenHash] = it.copy(kind = TokenRecord.Kind.USED_REFRESH, replay = replay) }
    }

    @Synchronized override fun hasCodeOrUnusedRefreshToken(connectionId: String, now: Long): Boolean =
        codes.values.any { it.connectionId == connectionId && it.expiresAt >= now } || listUnusedRefreshTokens(connectionId, now).isNotEmpty()

    @Synchronized override fun findUnusedRefreshTokenExpiresAt(connectionId: String, now: Long): Long? =
        listUnusedRefreshTokens(connectionId, now).maxOfOrNull { it.expiresAt }

    private fun listUnusedRefreshTokens(connectionId: String, now: Long): List<TokenRecord> =
        tokens.values.filter { it.connectionId == connectionId && it.kind == TokenRecord.Kind.REFRESH && it.expiresAt >= now }

    @Synchronized override fun deleteExpiredBefore(cutoff: Long) {
        codes.values.removeAll { it.expiresAt < cutoff }
        tokens.values.removeAll { it.expiresAt < cutoff }
    }
}
