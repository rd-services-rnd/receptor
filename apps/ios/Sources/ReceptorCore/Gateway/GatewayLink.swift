import Foundation

public actor GatewayLink {
    public static let maxAwaitingBodies = 16

    private struct RunningRequest {
        let entryId: UInt64
        let task: Task<Void, Never>
        let history: RequestHistory?
        let credit: ReplyCredit
    }

    private actor StartGate {
        private enum State {
            case pending
            case open
            case cancelled
        }

        private var state: State = .pending
        private var waiters: [CheckedContinuation<Bool, Never>] = []

        func wait() async -> Bool {
            switch state {
            case .pending:
                return await withCheckedContinuation { continuation in
                    waiters.append(continuation)
                }
            case .open:
                return true
            case .cancelled:
                return false
            }
        }

        func open() {
            guard state == .pending else {
                return
            }
            state = .open
            let pending = waiters
            waiters.removeAll()
            for continuation in pending {
                continuation.resume(returning: true)
            }
        }

        func cancel() {
            guard state == .pending else {
                return
            }
            state = .cancelled
            let pending = waiters
            waiters.removeAll()
            for continuation in pending {
                continuation.resume(returning: false)
            }
        }
    }

    nonisolated let recordConnection: ConnectionRecorder?
    private let handler: any GatewayRequestHandler
    private let busy: any GatewayBusyTracker
    private let reportUsageLimit: @Sendable (GatewayUsageLimit) async throws -> Void
    private let recordFailure: FailureRecorder
    private var running: [String: RunningRequest] = [:]
    private var awaitingBody: [String: (head: GatewayInput.AwaitsBody, history: RequestHistory?)] = [:]
    private var nextEntryId: UInt64 = 0

    public init(
        handler: any GatewayRequestHandler,
        recordConnection: ConnectionRecorder? = nil,
        busy: any GatewayBusyTracker = NoOpBusyTracker(),
        reportUsageLimit: @escaping @Sendable (GatewayUsageLimit) async throws -> Void,
        recordFailure: @escaping FailureRecorder
    ) {
        self.recordConnection = recordConnection
        self.handler = handler
        self.busy = busy
        self.reportUsageLimit = reportUsageLimit
        self.recordFailure = recordFailure
    }

    var isIdle: Bool {
        running.isEmpty && awaitingBody.isEmpty
    }

    public var activeRequestCount: Int {
        running.count
    }

    public var awaitingBodyCount: Int {
        awaitingBody.count
    }

    public func holdUntilBody(
        _ awaiting: GatewayInput.AwaitsBody,
        send: @escaping @Sendable (GatewayFrame) async throws -> Void
    ) async {
        let id = awaiting.head.id
        if awaitingBody.count >= Self.maxAwaitingBodies {
            refuse(id: id, send: send, failure: "Gateway requests awaiting a body are full")
            return
        }
        if awaitingBody[id] != nil {
            awaitingBody.removeValue(forKey: id)?.history?.finish(cancelled: true)
            refuse(id: id, send: send, failure: "Gateway request id reused")
            return
        }
        awaitingBody[id] = (awaiting, RequestHistory(awaiting.head, record: recordConnection))
    }

    public func startWithBody(
        _ body: GatewayInput.Body,
        phone: EnrolledPhone,
        confirm: (@Sendable () async -> Bool)? = nil,
        send: @escaping @Sendable (GatewayFrame) async throws -> Void
    ) async {
        guard let awaiting = awaitingBody.removeValue(forKey: body.id) else {
            refuse(id: body.id, send: send, failure: "Gateway body arrived for no request")
            return
        }
        guard let request = awaiting.head.complete(with: body) else {
            awaiting.history?.finish(failed: true)
            refuse(id: body.id, send: send, failure: "Gateway body didn't match its request")
            return
        }
        await start(request, phone: phone, history: awaiting.history, confirm: confirm, send: send)
    }

    public func start(
        _ request: GatewayInput.Request,
        phone: EnrolledPhone,
        confirm: (@Sendable () async -> Bool)? = nil,
        send: @escaping @Sendable (GatewayFrame) async throws -> Void
    ) async {
        await start(request, phone: phone, history: RequestHistory(request, record: recordConnection), confirm: confirm, send: send)
    }

    private func start(
        _ request: GatewayInput.Request,
        phone: EnrolledPhone,
        history: RequestHistory?,
        confirm: (@Sendable () async -> Bool)?,
        send: @escaping @Sendable (GatewayFrame) async throws -> Void
    ) async {
        if running[request.id] != nil {
            history?.finish(failed: true)
            recordFailure("Gateway request id reused")
            return
        }
        let entryId = nextEntryId
        nextEntryId &+= 1
        let credit = ReplyCredit()
        let exchange = GatewayExchange(request: request, credit: credit, confirm: confirm, send: send)
        let gate = StartGate()
        let task = Task { [handler, busy, recordFailure] in
            defer { history?.finish(cancelled: Task.isCancelled, failed: true) }
            guard await gate.wait() else {
                self.finishRequest(id: request.id, entryId: entryId)
                return
            }
            do {
                try Task.checkCancellation()
                history?.work(.running)
                try await RequestHistory.$current.withValue(history) {
                    try await handler.handle(request: request, phone: phone, exchange: exchange)
                }
            } catch is CancellationError {
                history?.finish(cancelled: true)
            } catch {
                recordFailure("Gateway request failed")
                do {
                    try await RequestHistory.$current.withValue(history) {
                        try await exchange.respondFailed()
                    }
                } catch is CancellationError {
                } catch {
                    recordFailure("Gateway failure reply failed")
                }
            }
            self.finishRequest(id: request.id, entryId: entryId)
            await busy.end()
        }
        running[request.id] = RunningRequest(entryId: entryId, task: task, history: history, credit: credit)
        await busy.begin()
        if Task.isCancelled || running[request.id]?.entryId != entryId {
            await gate.cancel()
            await busy.end()
            return
        }
        await gate.open()
    }

    public func grantCredit(id: String, bytes: Int64) async {
        if let entry = running[id] {
            await entry.credit.grant(bytes)
        }
    }

    public func startUsageLimitReport(_ limit: GatewayUsageLimit) async {
        Task { [reportUsageLimit, recordFailure] in
            do {
                try Task.checkCancellation()
                try await reportUsageLimit(limit)
            } catch is CancellationError {
            } catch {
                recordFailure("Gateway usage line report failed")
            }
        }
    }

    public func cancel(id: String) async {
        awaitingBody.removeValue(forKey: id)?.history?.finish(cancelled: true)
        if let entry = running.removeValue(forKey: id) {
            entry.history?.finish(cancelled: true)
            entry.task.cancel()
        }
    }

    public func cancelAll() async {
        for item in awaitingBody.values { item.history?.finish(cancelled: true) }
        awaitingBody.removeAll()
        let entries = Array(running.values)
        running.removeAll()
        for entry in entries {
            entry.history?.finish(cancelled: true)
            entry.task.cancel()
        }
    }

    private func finishRequest(id: String, entryId: UInt64) {
        if running[id]?.entryId == entryId {
            running.removeValue(forKey: id)
        }
    }

    private func refuse(
        id: String,
        send: @escaping @Sendable (GatewayFrame) async throws -> Void,
        failure: String
    ) {
        recordFailure(failure)
        Task { [recordFailure] in
            do {
                try Task.checkCancellation()
                for frame in GatewayRefusal.buildFrames(id: id) {
                    try await send(frame)
                }
            } catch is CancellationError {
            } catch {
                recordFailure("Gateway refusal reply failed")
            }
        }
    }
}
