import Foundation

final class PendingSignIns: @unchecked Sendable {
    static let expiredMessage = "This sign-in has expired. Start again from your app."

    private let clock: any Clock
    private let lock: NSRecursiveLock
    private let pollWaitMs: Int64
    private let log: @Sendable (OAuthAuditAction, String, String) -> Void
    private var byId: [String: PendingSignIn] = [:]

    init(
        clock: any Clock,
        lock: NSRecursiveLock,
        pollWaitMs: Int64,
        log: @escaping @Sendable (OAuthAuditAction, String, String) -> Void
    ) {
        self.clock = clock
        self.lock = lock
        self.pollWaitMs = pollWaitMs
        self.log = log
    }

    func find(id: String) -> PendingSignIn? {
        byId[id]
    }

    func listAll() -> [PendingSignIn] {
        Array(byId.values)
    }

    func findStaging(codeHash: String) -> PendingSignIn? {
        byId.values.first { $0.stagedReplacement?.code.codeHash == codeHash }
    }

    func dropReplacements(ofGrant grant: String) {
        for signIn in byId.values where signIn.stagedReplacement?.replacedGrant == grant {
            signIn.stagedReplacement = nil
        }
    }

    func create(_ signIn: PendingSignIn) {
        byId[signIn.info.id] = signIn
    }

    func deleteOver(nowMs: Int64) {
        byId = byId.filter { !$0.value.isOver(nowMs: nowMs) }
    }

    func isFullFor(source: SignInSource, nowMs: Int64) -> Bool {
        PendingSignIn.isFullFor(source: source, all: Array(byId.values), nowMs: nowMs)
    }

    func listClientIdsInUse(nowMs: Int64) -> [String] {
        byId.values.filter { !$0.isAbandoned(nowMs: nowMs) }.map(\.info.clientId)
    }

    func poll(id: String) async -> AuthorizeReply {
        enum InitialStep {
            case missing
            case decided(PendingSignIn, SignInDecision)
            case expired(PendingSignIn)
            case wait(PendingSignIn, Int64)
            case pending(PendingSignIn)
        }

        let step: InitialStep = lock.withLock {
            guard let pending = byId[id] else {
                return .missing
            }
            if let decision = pending.findDecision() {
                return .decided(pending, decision)
            }
            let approvalLeftMs = pending.info.deadlineMs - clock.nowMs()
            if approvalLeftMs <= 0 {
                return .expired(pending)
            }
            let waitMs = min(pollWaitMs, approvalLeftMs)
            if waitMs > 0 {
                return .wait(pending, waitMs)
            }
            return .pending(pending)
        }

        switch step {
        case .missing:
            return AuthServer.pageError(Self.expiredMessage)
        case .decided(let pending, let decision):
            return handBack(pending, decision: decision)
        case .expired(let pending):
            return expire(pending)
        case .pending(let pending):
            return AuthorizeReply(
                kind: "pending",
                pendingId: id,
                clientName: pending.info.clientName,
                matchNumber: pending.info.match.answer
            )
        case .wait(let pending, let waitMs):
            if let decision = await awaitDecision(for: pending, timeoutMs: waitMs) {
                return handBack(pending, decision: decision)
            }
            let timedOut = lock.withLock {
                clock.nowMs() >= pending.info.deadlineMs
            }
            if timedOut {
                return expire(pending)
            }
            return AuthorizeReply(
                kind: "pending",
                pendingId: id,
                clientName: pending.info.clientName,
                matchNumber: pending.info.match.answer
            )
        }
    }

    private func awaitDecision(for pending: PendingSignIn, timeoutMs: Int64) async -> SignInDecision? {
        let waiterId = UUID()
        return await withCheckedContinuation { continuation in
            let gate = WaiterGate(continuation)
            let immediate = lock.withLock {
                pending.registerWaiter(id: waiterId, resume: { gate.finish($0) })
            }
            if let immediate {
                gate.finish(immediate)
                return
            }
            let task = Task {
                try? await Task.sleep(nanoseconds: UInt64(timeoutMs) * 1_000_000)
                let removed = lock.withLock {
                    pending.removeWaiter(id: waiterId)
                }
                if removed {
                    gate.finish(nil)
                }
            }
            gate.attachTimeout(task)
        }
    }

    private func handBack(_ pending: PendingSignIn, decision: SignInDecision) -> AuthorizeReply {
        if decision.isExpired(nowMs: clock.nowMs()) {
            lock.withLock {
                if pending.isOver(nowMs: clock.nowMs()), byId[pending.info.id] === pending {
                    byId.removeValue(forKey: pending.info.id)
                }
            }
            return AuthServer.pageError(Self.expiredMessage)
        }
        let shouldLog = lock.withLock {
            pending.markHandedBack()
        }
        if shouldLog {
            let outcome = (decision.reply.redirect?.contains("error=") == true) ? SignInOutcome.declined.text : AuditLog.okOutcome
            log(
                .signInHandedBack,
                "\(pending.info.clientName): the sign-in page picked up the answer",
                outcome
            )
        }
        return decision.reply
    }

    private func expire(_ pending: PendingSignIn) -> AuthorizeReply {
        let existingDecision: SignInDecision? = lock.withLock {
            if let decision = pending.findDecision() {
                return decision
            }
            if pending.info.phoneName == nil, byId[pending.info.id] === pending {
                byId.removeValue(forKey: pending.info.id)
            }
            return nil
        }
        if let existingDecision {
            return handBack(pending, decision: existingDecision)
        }
        return pending.buildDeniedReply(description: "Not approved on the phone in time")
    }
}

private final class WaiterGate: @unchecked Sendable {
    private let lock = NSLock()
    private var resumed = false
    private var timeoutTask: Task<Void, Never>?
    private let continuation: CheckedContinuation<SignInDecision?, Never>

    init(_ continuation: CheckedContinuation<SignInDecision?, Never>) {
        self.continuation = continuation
    }

    func finish(_ result: SignInDecision?) {
        let outcome: (Bool, Task<Void, Never>?) = lock.withLock {
            guard !resumed else {
                return (false, nil)
            }
            resumed = true
            let task = timeoutTask
            timeoutTask = nil
            return (true, task)
        }
        guard outcome.0 else {
            return
        }
        outcome.1?.cancel()
        continuation.resume(returning: result)
    }

    func attachTimeout(_ task: Task<Void, Never>) {
        let shouldCancel = lock.withLock {
            if resumed {
                return true
            }
            timeoutTask = task
            return false
        }
        if shouldCancel {
            task.cancel()
        }
    }
}
