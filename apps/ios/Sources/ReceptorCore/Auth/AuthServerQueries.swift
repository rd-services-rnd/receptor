import Foundation

extension AuthServer {
    public func recordCallUse(connectionId: String) {
        let nowMs = clock.nowMs()
        guard let connection = store.findConnection(id: connectionId) else {
            return
        }
        if nowMs > connection.lastUsedAt {
            store.touchConnection(id: connectionId, atMs: nowMs)
        }
    }

    public func findConnectionForGrant(_ grant: String) -> Connection? {
        gate() == nil ? store.findConnectionByGrant(grant) : nil
    }

    public func findConnectionIdForGrantEvenWhenClosed(_ grant: String) -> String? {
        store.findConnectionByGrant(grant)?.id
    }

    @discardableResult
    public func revoke(connectionId: String) -> ConnectionRef? {
        signInLock.withLock { remover.remove(id: connectionId).hostedRef }
    }

    public func update(connectionId: String, change: (Connection) -> Connection) -> Connection? {
        guard let existing = store.findConnection(id: connectionId) else {
            return nil
        }
        let changed = change(existing)
        let updated = Connection(
            id: existing.id,
            clientId: existing.clientId,
            clientName: changed.clientName,
            redirectUri: changed.redirectUri,
            grant: existing.grant,
            createdAt: changed.createdAt,
            lastUsedAt: changed.lastUsedAt,
            signedInAt: changed.signedInAt,
            name: changed.name,
            via: changed.via,
            path: changed.path
        )
        store.saveConnection(updated)
        return updated
    }

    public func findConnection(id: String) -> Connection? {
        gate() == nil ? store.findConnection(id: id) : nil
    }

    public func listConnections() -> [Connection] {
        store.listConnections().sorted { $0.createdAt < $1.createdAt }
    }

    public func isSignedIn(connectionId: String) -> Bool {
        store.hasCodeOrUnusedRefreshToken(connectionId: connectionId, nowMs: clock.nowMs())
    }

    public func findRefreshExpiresAt(connectionId: String) -> Int64? {
        store.findUnusedRefreshTokenExpiresAt(connectionId: connectionId, nowMs: clock.nowMs())
    }

    func decline(
        _ pending: PendingSignIn,
        nowMs: Int64
    ) -> (Connection?, [@Sendable (SignInDecision?) -> Void], SignInDecision?) {
        let decision = SignInDecision.build(
            reply: pending.buildDeniedReply(description: "Declined on the phone"),
            nowMs: nowMs
        )
        return (nil, pending.decide(decision), decision)
    }

    func buildTargetConnection(
        pending: PendingAuthorization,
        ref: ConnectionRef?,
        grant: String,
        name: String?,
        via: String,
        target: SignInTarget,
        nowMs: Int64
    ) -> Connection? {
        guard let kept = findSameClientConnection(pending: pending, ref: ref) else {
            switch target {
            case .newAgent:
                return SignInConnection.buildNew(
                    id: ids.short(length: 8),
                    grant: grant,
                    pending: pending,
                    name: name,
                    via: via,
                    nowMs: nowMs
                )
            case .replace(let connectionId):
                return findReplaceable(clientName: pending.clientName, connectionId: connectionId).map {
                    SignInConnection.buildReplacement(kept: $0, grant: grant, pending: pending, via: via)
                }
            }
        }
        return SignInConnection.buildReplacement(kept: kept, grant: grant, pending: pending, via: via)
    }

    private func findSameClientConnection(pending: PendingAuthorization, ref: ConnectionRef?) -> Connection? {
        let matches = store.listConnections().filter { $0.clientId == pending.clientId && $0.path == pending.path }
        let named = ref.flatMap { ref in matches.first { $0.hostedRef == ref || $0.id == ref.value } }
        return named ?? matches.first
    }

    func markClientFinished(clientId: String) {
        guard let client = store.findClient(clientId: clientId), client.registration == .unfinished else {
            return
        }
        store.saveClient(
            OAuthClient(
                clientId: client.clientId,
                clientName: client.clientName,
                redirectUris: client.redirectUris,
                secretHash: client.secretHash,
                createdAt: client.createdAt,
                metadataDocument: client.metadataDocument,
                registration: .finished
            )
        )
    }

    func recordTokenRefusalWithinRateLimit(_ refusal: OAuthTokenRefusal, knownConnectionId: String? = nil) -> Principal? {
        if tokenRefusals.admit(knownCaller: knownConnectionId) {
            log(.tokenRefused, refusal.detail, refusal.outcome)
        }
        return nil
    }

    func findApprovedClient(clientId: String?) -> OAuthClient? {
        guard let clientId, let client = store.findClient(clientId: clientId), client.registration == .finished else {
            return nil
        }
        return client
    }

    func recordSignInRefusalWithinRateLimit(client: OAuthClient?, grantType: OAuthGrantType?, reason: String) {
        let isAdmitted = OAuthSignInRefusal.endsASignIn(reason: reason)
            || signInRefusals.admit(knownCaller: client?.clientId)
        guard isAdmitted else {
            return
        }
        let detail = OAuthSignInRefusal.build(
            client: client?.clientName ?? OAuthSignInRefusal.unknownClient,
            grant: grantType?.rawValue ?? OAuthSignInRefusal.unknownGrant,
            reason: reason
        )
        log(.signInToken, detail, OAuthSignInRefusal.outcome)
    }

    func findReplaceable(clientName: String, connectionId: String) -> Connection? {
        guard let candidate = store.findConnection(id: connectionId),
              ReplaceableAgents.isReplaceable(clientName: clientName, connection: candidate, isSignedIn: isSignedIn) else {
            return nil
        }
        return candidate
    }

    func resolveAndStoreClient(_ reference: ClientReference) -> OAuthClient? {
        switch reference {
        case .registered(let id):
            return store.findClient(clientId: id)
        case .unknown:
            return nil
        case .metadata(let id, let name, let redirectUris):
            return storeMetadataClient(id: id, name: name, redirectUris: redirectUris)
        }
    }

    private func storeMetadataClient(id: String, name: String, redirectUris: [String]) -> OAuthClient {
        let nowMs = clock.nowMs()
        deleteUnfinishedRegistrations(nowMs: nowMs)
        let existing = store.findClient(clientId: id)
        let firstSeen = (existing?.registration == .unfinished ? existing?.createdAt : nil) ?? nowMs
        let client = OAuthClient(
            clientId: id,
            clientName: name,
            redirectUris: redirectUris,
            secretHash: nil,
            createdAt: firstSeen,
            metadataDocument: true,
            registration: existing?.registration ?? .unfinished
        )
        store.saveClient(client)
        return client
    }

    func deleteUnfinishedRegistrations(nowMs: Int64) {
        let inUse = Set(store.listConnections().map(\.clientId))
            .union(signIns.listClientIdsInUse(nowMs: nowMs))
        let toDelete = UnfinishedRegistrations.listToDelete(
            clients: store.listClients(),
            inUseClientIds: inUse,
            nowMs: nowMs
        )
        for client in toDelete {
            store.deleteClient(clientId: client.clientId)
        }
    }
}
