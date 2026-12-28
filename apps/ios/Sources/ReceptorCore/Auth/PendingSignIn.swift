import Foundation

final class PendingSignIn: @unchecked Sendable {
    static let maxWaiting = 6
    static let maxWaitingPerSource = 2
    static let abandonedAfterMs: Int64 = 2 * AuthServer.approvalTimeoutMs

    let info: PendingAuthorization
    let state: String?
    let codeChallenge: String
    let resource: String?
    let issuer: String
    let connectionRef: ConnectionRef?
    let source: SignInSource

    var stagedReplacement: StagedReplacement?

    private var decision: SignInDecision?
    private var handedBack = false
    private var waiters: [UUID: @Sendable (SignInDecision?) -> Void] = [:]

    init(
        info: PendingAuthorization,
        state: String?,
        codeChallenge: String,
        resource: String?,
        issuer: String,
        source: SignInSource,
        connectionRef: ConnectionRef? = nil
    ) {
        self.info = info
        self.state = state
        self.codeChallenge = codeChallenge
        self.resource = resource
        self.issuer = issuer
        self.source = source
        self.connectionRef = connectionRef
    }

    func decide(_ decided: SignInDecision) -> [@Sendable (SignInDecision?) -> Void] {
        guard decision == nil else {
            return []
        }
        decision = decided
        let activeWaiters = Array(waiters.values)
        waiters.removeAll()
        return activeWaiters
    }

    func isDecided() -> Bool {
        decision != nil
    }

    func findDecision() -> SignInDecision? {
        decision
    }

    func registerWaiter(
        id: UUID,
        resume: @escaping @Sendable (SignInDecision?) -> Void
    ) -> SignInDecision? {
        if let decision {
            return decision
        }
        waiters[id] = resume
        return nil
    }

    func removeWaiter(id: UUID) -> Bool {
        waiters.removeValue(forKey: id) != nil
    }

    func markHandedBack() -> Bool {
        guard !handedBack else {
            return false
        }
        handedBack = true
        return true
    }

    func buildCodeReply(code: String) -> AuthorizeReply {
        var params: [(String, String)] = [("code", code)]
        if let state {
            params.append(("state", state))
        }
        params.append(("iss", issuer))
        return AuthorizeReply(
            kind: "redirect",
            redirect: AuthServer.buildRedirect(info.redirectUri, params: params)
        )
    }

    func buildCode(code: String, connection: Connection, expiresAtMs: Int64) -> AuthCode {
        AuthCode(
            codeHash: OAuthCrypto.sha256Hex(code),
            connectionId: connection.id,
            clientId: connection.clientId,
            redirectUri: info.redirectUri,
            codeChallenge: codeChallenge,
            resource: resource,
            expiresAt: expiresAtMs
        )
    }

    func buildDeniedReply(description: String) -> AuthorizeReply {
        AuthorizeReply(
            kind: "redirect",
            redirect: AuthServer.errorRedirect(
                base: info.redirectUri,
                error: "access_denied",
                description: description,
                state: state,
                issuer: issuer
            )
        )
    }

    func isAwaitingOwner(nowMs: Int64) -> Bool {
        !isDecided() && nowMs < info.deadlineMs
    }

    func isAbandoned(nowMs: Int64) -> Bool {
        nowMs - info.createdAt > Self.abandonedAfterMs
    }

    func isOver(nowMs: Int64) -> Bool {
        if let expiresAtMs = info.expiresAtMs, nowMs < expiresAtMs { return false }
        return decision?.isExpired(nowMs: nowMs) ?? isAbandoned(nowMs: nowMs)
    }

    static func isFullFor(source: SignInSource, all: [PendingSignIn], nowMs: Int64) -> Bool {
        let awaiting = all.filter { $0.isAwaitingOwner(nowMs: nowMs) }
        return awaiting.count >= maxWaiting
            || awaiting.filter { $0.source == source }.count >= maxWaitingPerSource
    }
}
