import Foundation

extension Connection {
    public var hostedRef: ConnectionRef? {
        guard path == .receptorAddress else { return nil }
        return try? ConnectionRef.parse(String(OAuthCrypto.sha256Hex(grant).prefix(32)))
    }

    public func hasJustSignedIn(nowMs: Int64) -> Bool {
        signedInAt.map { nowMs - $0 < Self.newSignInMs } ?? false
    }

    private static let newSignInMs: Int64 = 600_000
}

extension AuthServer {
    public func buildHealth(isStoreRead: Bool) -> [String: JsonValue] {
        let ok: [String: JsonValue] = ["ok": .bool(true)]
        guard isStoreRead else { return ok }
        let refs = listConnections().compactMap(\.hostedRef)
        return ok.merging(["connections": .array(refs.map { .object(["ref": .string($0.value)]) })]) { $1 }
    }

    public func findHostedConnection(_ ref: ConnectionRef) -> Connection? {
        let matches = store.listConnections().filter { $0.hostedRef == ref }
        return matches.count == 1 ? matches.first : nil
    }

    public func signOut(_ ref: ConnectionRef) -> Connection? {
        signInLock.withLock {
            guard let current = findHostedConnection(ref) else { return nil }
            let wasSignedIn = isSignedIn(connectionId: current.id)
            signIns.dropReplacements(ofGrant: current.grant)
            store.deleteCodesAndTokens(connectionId: current.id)
            return wasSignedIn ? current : nil
        }
    }
}

extension RemoteNarrowing {
    public func resolvingHostedRef(in connections: [Connection]) -> RemoteNarrowing {
        guard let match = connections.first(where: { $0.hostedRef?.value == toRefText() }),
              let local = try? ConnectionRef.parse(match.id) else { return self }
        switch self {
        case .revokeConnection: return .revokeConnection(local)
        case .pauseAgent: return .pauseAgent(local)
        default: return self
        }
    }
}
