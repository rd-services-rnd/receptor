import Foundation
import ReceptorProtocol

public final class AuthServer: Authority, @unchecked Sendable {
    public static let accessTtlMs: Int64 = 15 * 60_000
    public static let refreshTtlMs: Int64 = 30 * 24 * 3600_000
    public static let codeTtlMs: Int64 = 2 * 60_000
    public static let approvalTimeoutMs: Int64 = DeviceSetsConstants.approvalTimeoutMs
    public static let defaultPollWaitMs: Int64 = 15_000
    public static let tooManyWaiting = "Too many sign-ins waiting on the phone"
    public static let maxClients = 200
    public static let tokenRefusalsRecordedPerMinute = 6
    public static let pairingClosed = "Open Receptor on your phone and tap Connect an agent, then try again."
    public static let incompleteLink = "This sign-in link is incomplete. Start again from your app."
    public static let appNotSetUp = "This app isn't set up to connect to this phone. Remove Receptor from your app and add it again."
    public static let returnAddressChanged = "This app's sign-in doesn't match how it was set up. Remove Receptor from your app and add it again."

    let store: any OAuthStore
    let clock: any Clock
    let onPending: @Sendable (PendingAuthorization) -> Void
    let gate: @Sendable () -> String?
    let log: @Sendable (OAuthAuditAction, String, String) -> Void
    let ids: Ids
    let recordInputFailure: @Sendable (String) -> Void
    let pairing: PairingWindow
    let findExecMode: @Sendable (String) -> ExecMode
    let signInLock = NSRecursiveLock()
    let signIns: PendingSignIns
    let remover: ConnectionRemover
    let tokens: TokenIssuer
    let tokenRefusals: OAuthRefusalLimits
    let signInRefusals: OAuthRefusalLimits

    public init(
        store: any OAuthStore,
        clock: any Clock,
        onPending: @escaping @Sendable (PendingAuthorization) -> Void,
        gate: @escaping @Sendable () -> String? = { nil },
        log: @escaping @Sendable (OAuthAuditAction, String, String) -> Void = { _, _, _ in },
        onRemoved: @escaping @Sendable (RemovedConnection) -> Void = { _ in },
        onReplaced: @escaping @Sendable (ReplacedSignIn) -> Void = { _ in },
        ids: Ids,
        recordInputFailure: @escaping @Sendable (String) -> Void,
        pairing: PairingWindow,
        findExecMode: @escaping @Sendable (String) -> ExecMode = { _ in .receptor },
        pollWaitMs: Int64 = AuthServer.defaultPollWaitMs
    ) {
        self.store = store
        self.clock = clock
        self.onPending = onPending
        self.gate = gate
        self.log = log
        self.ids = ids
        self.recordInputFailure = recordInputFailure
        self.pairing = pairing
        self.findExecMode = findExecMode
        self.signIns = PendingSignIns(clock: clock, lock: signInLock, pollWaitMs: pollWaitMs, log: log)
        self.remover = ConnectionRemover(store: store, onRemoved: onRemoved)
        self.tokens = TokenIssuer(store: store, signIns: signIns, remover: remover, onReplaced: onReplaced, ids: ids)
        self.tokenRefusals = OAuthRefusalLimits(clock: clock)
        self.signInRefusals = OAuthRefusalLimits(clock: clock)
    }

    public func findRegistrationRefusal() async -> AuthReply? {
        findRegistrationRefusalSync()
    }

    public func register(metadata: [String: JsonValue]) async -> AuthReply {
        registerSync(RegistrationInput.parse(metadata, recordInputFailure: recordInputFailure))
    }

    public func authorize(
        params: [String: String],
        clientMetadata: [String: JsonValue]?,
        issuer: String,
        resource: String,
        source: SignInSource,
        approval: NamedApproval? = nil
    ) async -> AuthorizeReply {
        let input = AuthorizationInput.parse(
            params: params,
            metadata: clientMetadata,
            resource: resource,
            recordInputFailure: recordInputFailure
        )
        return authorizeSync(input: input, issuer: issuer, source: source, approval: approval)
    }

    public func poll(pendingId: String) async -> AuthorizeReply {
        await signIns.poll(id: pendingId)
    }

    @discardableResult
    public func decide(
        pendingId: String,
        approve: Bool,
        name: String? = nil,
        via: String = "",
        target: SignInTarget = .newAgent,
        saveOwnerChoices: (Connection) -> Bool = { _ in true }
    ) -> Connection? {
        let outcome: (Connection?, [@Sendable (SignInDecision?) -> Void], SignInDecision?) = signInLock.withLock {
            guard let pending = signIns.find(id: pendingId), !pending.isDecided() else {
                return (nil, [], nil)
            }
            let nowMs = clock.nowMs()
            guard pending.isAwaitingOwner(nowMs: nowMs) else {
                return (nil, [], nil)
            }
            if !approve || gate() != nil {
                return decline(pending, nowMs: nowMs)
            }
            let grant = "rg_" + ids.token()
            guard let connection = buildTargetConnection(pending: pending.info, ref: pending.connectionRef, grant: grant, name: name, via: via, target: target, nowMs: nowMs) else {
                return decline(pending, nowMs: nowMs)
            }
            guard saveOwnerChoices(connection) else {
                return decline(pending, nowMs: nowMs)
            }
            markClientFinished(clientId: pending.info.clientId)
            let code = ids.token()
            let decision = SignInDecision.build(reply: pending.buildCodeReply(code: code), nowMs: nowMs)
            let authCode = pending.buildCode(code: code, connection: connection, expiresAtMs: decision.expiresAtMs)
            if let current = store.findConnection(id: connection.id) {
                pending.stagedReplacement = StagedReplacement(connection: connection, code: authCode, replacedGrant: current.grant)
            } else {
                store.createSignIn(connection: connection, code: authCode)
            }
            return (connection, pending.decide(decision), decision)
        }
        if let decision = outcome.2 {
            for waiter in outcome.1 {
                waiter(decision)
            }
        }
        return outcome.0
    }

    public func token(
        form: [String: String],
        basic: (String, String)?,
        resource: String
    ) async -> AuthReply {
        let input = TokenInput.parse(form: form, basic: basic, resource: resource)
        if case .refresh = input.grant { RequestHistory.current?.beginRenewal() }
        let reply = signInLock.withLock { tokenReply(input: input, resource: resource) }
        let client = findApprovedClient(clientId: input.clientId)
        if (200...299).contains(reply.status) {
            if input.grantType == .authorizationCode {
                log(.signInToken, "\(client?.clientName ?? OAuthSignInRefusal.unknownClient): sign-in finished", AuditLog.okOutcome)
            }
        } else {
            recordSignInRefusalWithinRateLimit(
                client: client,
                grantType: input.grantType,
                reason: reply.body["error_description"]?.stringValue ?? String(reply.status)
            )
        }
        return reply
    }

    public func check(accessToken: String, resource: String) async -> Principal? {
        if gate() != nil {
            return nil
        }
        guard let record = store.findToken(tokenHash: OAuthCrypto.sha256Hex(accessToken)),
              record.kind == .access else {
            return recordTokenRefusalWithinRateLimit(.unknownToken)
        }
        let nowMs = clock.nowMs()
        if record.expiresAt < nowMs {
            return nil
        }
        guard let connection = store.findConnection(id: record.connectionId) else {
            return recordTokenRefusalWithinRateLimit(.unknownToken)
        }
        guard Self.sameResource(record.resource, resource) else {
            return recordTokenRefusalWithinRateLimit(.otherAddress(connection.name), knownConnectionId: connection.id)
        }
        if let rotatedFromHash = record.rotatedFromHash {
            tokens.endReplayOnFirstUse(access: record, usedRefreshHash: rotatedFromHash)
        }
        return connection.principal(execMode: findExecMode(connection.id))
    }

    public func available() async -> Bool {
        gate() == nil
    }

    public func revokeAll() {
        for connection in store.listConnections() {
            remover.remove(id: connection.id)
        }
        let notifications: [([@Sendable (SignInDecision?) -> Void], SignInDecision)] = signInLock.withLock {
            let nowMs = clock.nowMs()
            return signIns.listAll().map { pending in
                let decision = SignInDecision.build(
                    reply: pending.buildDeniedReply(description: "Access switched off on the phone"),
                    nowMs: nowMs
                )
                return (pending.decide(decision), decision)
            }
        }
        for (waiters, decision) in notifications {
            for waiter in waiters {
                waiter(decision)
            }
        }
    }
}
