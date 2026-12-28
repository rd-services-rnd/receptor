package receptor.core.auth

internal object SignInConnection {
    fun find(pending: PendingAuthorization, target: SignInTarget, store: OAuthStore, isSignedIn: (String) -> Boolean,
             ids: receptor.core.Ids, grant: String, name: String?, via: String, now: Long): Connection? {
        val expected = pending.reconnect
        val current = SignInTargets.resolve(pending, store.connections(), expected?.id)
        if (expected?.grant != current?.grant) return null
        if (target == SignInTarget.NewAgent) return buildNew(ids.short(8), grant, pending, name, via, now)
        val kept = store.connection((target as SignInTarget.Replace).connectionId) ?: return null
        if (expected == null && !SignInTargets.isReplaceable(pending.clientName, kept, isSignedIn)) return null
        return buildReplacement(kept, grant, pending, via)
    }

    private fun buildNew(id: String, grant: String, pending: PendingAuthorization, name: String?, via: String, now: Long) = Connection(
        id = id,
        clientId = pending.clientId,
        clientName = pending.clientName,
        redirectUri = pending.redirectUri,
        grant = grant,
        createdAt = now,
        lastUsedAt = now,
        name = name ?: pending.clientName,
        via = via,
        path = pending.path,
    )

    fun buildReplacement(kept: Connection, grant: String, pending: PendingAuthorization, via: String) = kept.copy(
        clientId = pending.clientId,
        clientName = pending.clientName,
        redirectUri = pending.redirectUri,
        grant = grant,
        signedInAt = null,
        via = via,
        path = pending.path,
    )
}
