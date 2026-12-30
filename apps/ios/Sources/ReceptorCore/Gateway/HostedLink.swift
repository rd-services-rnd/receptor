import Foundation
import ReceptorProtocol

public actor HostedLink {
    public static let relayDeletedCloseCode = RelayControlConstants.deletedCloseCode
    public static let initialBackoffMs: Int64 = 2_000
    public static let maxBackoffMs: Int64 = 300_000
    public static let pingIntervalMs: Int64 = 240_000
    public static let cancelledCloseCode = 1000
    public static let cancelledCloseReason = "cancelled"
    public static let closedByServersText = "Receptor's servers closed the connection"

    public static func giveUpFailedText(deviceNoun: String) -> String {
        "Couldn't reach Receptor's servers to remove this \(deviceNoun). Try again."
    }

    enum SessionOutcome: Sendable {
        case closed(isDeletedByRelay: Bool)
        case unauthorizedHandshake
        case failed(any Error)
        case cancelled
    }

    public nonisolated let control: String
    nonisolated let base: String

    let pass: HostedEnrolPass
    let store: any GatewayEnrolmentStore
    let gateway: GatewayLink
    let http: any GatewayHttpPort
    let webSocket: any GatewayWebSocketPort
    let sleeper: any GatewaySleeper
    let clock: any Clock
    let recordFailure: FailureRecorder
    let initialBackoffMs: Int64
    let maxBackoffMs: Int64
    let pingIntervalMs: Int64
    let socketHeaders: PhoneSocketHeaders
    let reconnect: HostedLinkReconnect
    let onStateChange: (@Sendable (HostedLinkState, LinkedAccount.Change) -> Void)?
    let onConnectionReady: (@Sendable (ConnectionRef) -> Void)?

    public private(set) var state: HostedLinkState = .off
    public private(set) var route: GatewayRoute?
    public private(set) var stateHistory: [HostedLinkState] = []

    var ready = false
    var isLinked = true
    var loopTask: Task<Void, Never>?
    var loopGeneration: UInt64 = 0
    var activeSessionTask: Task<SessionOutcome, Never>?
    var openedAt: ContinuousClock.Instant?
    var activeSession: (any GatewayWebSocketSession)?
    var sleepTask: Task<Void, Never>?
    var nextSleepId: UInt64 = 0
    var activeSleepId: UInt64?
    var signalWakeContinuation: CheckedContinuation<Bool, Never>?
    var backoffMs: Int64
    var isEnrolling = false
    var isAttemptingConnectOrEnrol = false
    var pendingEndings: Set<ConnectionRef> = []
    var isConnected = false
    var retryOnFailure = false
    var cancelledForReconnect = false
    var pendingSignalWhileWaiting = false
    private var nextWaiterId: UInt64 = 0
    private var stateWaiters: [UInt64: (predicate: @Sendable (HostedLinkState) -> Bool, continuation: CheckedContinuation<Void, Never>)] = [:]
    private var routeWaiters: [UInt64: (predicate: @Sendable (GatewayRoute?) -> Bool, continuation: CheckedContinuation<Void, Never>)] = [:]

    public init(
        control: String,
        pass: HostedEnrolPass,
        store: any GatewayEnrolmentStore,
        gateway: GatewayLink,
        http: any GatewayHttpPort,
        webSocket: any GatewayWebSocketPort,
        sleeper: any GatewaySleeper = SystemGatewaySleeper(),
        clock: any Clock = SystemClock(),
        recordFailure: @escaping FailureRecorder,
        initialBackoffMs: Int64 = HostedLink.initialBackoffMs,
        maxBackoffMs: Int64 = HostedLink.maxBackoffMs,
        pingIntervalMs: Int64 = HostedLink.pingIntervalMs,
        socketHeaders: PhoneSocketHeaders = PhoneSocketHeaders(appVersion: nil, deviceName: nil),
        reconnect: HostedLinkReconnect = .automatic,
        onStateChange: (@Sendable (HostedLinkState, LinkedAccount.Change) -> Void)? = nil,
        onConnectionReady: (@Sendable (ConnectionRef) -> Void)? = nil
    ) {
        let normalizedControl = Self.normalizeControl(control)
        self.control = normalizedControl
        self.base = Self.controlBase(for: normalizedControl)
        self.pass = pass
        self.store = store
        self.gateway = gateway
        self.http = http
        self.webSocket = webSocket
        self.sleeper = sleeper
        self.clock = clock
        self.recordFailure = recordFailure
        self.initialBackoffMs = initialBackoffMs
        self.maxBackoffMs = maxBackoffMs
        self.pingIntervalMs = pingIntervalMs
        self.socketHeaders = socketHeaders
        self.reconnect = reconnect
        self.onStateChange = onStateChange
        self.onConnectionReady = onConnectionReady
        self.backoffMs = initialBackoffMs
    }

    public func host() async -> String? {
        guard ready else {
            return nil
        }
        return await findEnrolment()?.host
    }

    public func start() {
        guard loopTask == nil else {
            return
        }
        loopGeneration &+= 1
        let generation = loopGeneration
        loopTask = Task {
            await self.runLoop(generation: generation)
        }
    }

    public func stop(
        closeCode: Int = HostedLink.cancelledCloseCode,
        reason: String = HostedLink.cancelledCloseReason,
        historyReason: ConnectionEvent.Reason = .stopped
    ) async {
        loopGeneration &+= 1
        loopTask?.cancel()
        loopTask = nil
        let closing = cancelActiveSession(closeCode: closeCode, reason: reason, historyReason: historyReason)
        finishBackoffSleep(wokeBySignal: false)
        isAttemptingConnectOrEnrol = false
        isConnected = false
        isEnrolling = false
        let generation = loopGeneration
        await gateway.cancelAll()
        await closing?.value
        guard loopGeneration == generation else { return }
        setRoute(nil)
        setState(.off)
    }

    public func sendNetworkSignal(_ signal: NetworkSignal) async {
        switch signal {
        case .none:
            return
        case .retry:
            if isConnected {
                return
            }
            if isAttemptingConnectOrEnrol {
                retryOnFailure = true
            }
            if signalWakeContinuation != nil {
                finishBackoffSleep(wokeBySignal: true)
            } else if loopTask != nil && !isAttemptingConnectOrEnrol {
                pendingSignalWhileWaiting = true
            }
        case .reconnect:
            if isAttemptingConnectOrEnrol && !isEnrolling {
                cancelledForReconnect = true
                _ = cancelActiveSession(historyReason: .replaced)
            } else if isEnrolling {
                retryOnFailure = true
            }
            if signalWakeContinuation != nil {
                finishBackoffSleep(wokeBySignal: true)
            } else if loopTask != nil && !isAttemptingConnectOrEnrol {
                pendingSignalWhileWaiting = true
            }
        }
    }

    public func waitForState(where predicate: @Sendable @escaping (HostedLinkState) -> Bool) async {
        if predicate(state) {
            return
        }
        let waiterId = nextWaiterId
        nextWaiterId &+= 1
        await withTaskCancellationHandler {
            await withCheckedContinuation { continuation in
                if Task.isCancelled || predicate(state) {
                    continuation.resume()
                    return
                }
                stateWaiters[waiterId] = (predicate, continuation)
            }
        } onCancel: {
            Task {
                await self.cancelStateWaiter(id: waiterId)
            }
        }
    }

    public func waitForRoute(where predicate: @Sendable @escaping (GatewayRoute?) -> Bool) async {
        if predicate(route) {
            return
        }
        let waiterId = nextWaiterId
        nextWaiterId &+= 1
        await withTaskCancellationHandler {
            await withCheckedContinuation { continuation in
                if Task.isCancelled || predicate(route) {
                    continuation.resume()
                    return
                }
                routeWaiters[waiterId] = (predicate, continuation)
            }
        } onCancel: {
            Task {
                await self.cancelRouteWaiter(id: waiterId)
            }
        }
    }

    func findEnrolment() async -> HostedEnrolment? {
        guard let loaded = await store.findEnrolment(), loaded.control == control else {
            return nil
        }
        return loaded
    }

    func setState(_ newState: HostedLinkState, accountChange: LinkedAccount.Change = .refresh) {
        state = newState
        stateHistory.append(newState)
        onStateChange?(newState, accountChange)
        for (id, waiter) in stateWaiters where waiter.predicate(newState) {
            stateWaiters.removeValue(forKey: id)
            waiter.continuation.resume()
        }
    }

    func setRoute(_ newRoute: GatewayRoute?) {
        route = newRoute
        for (id, waiter) in routeWaiters where waiter.predicate(newRoute) {
            routeWaiters.removeValue(forKey: id)
            waiter.continuation.resume()
        }
    }

    func forgetAddressDeletedElsewhere() async {
        await store.forgetEnrolment(
            report: HostedGiveUpReport(atMs: clock.nowMs(), request: nil, result: .done)
        )
        setState(.givenUp)
    }

    func enrol() async throws -> HostedEnrolment {
        guard let fields = pass.toEnrolFields() else {
            throw HostedEnrolmentError.failed(ownerText: HostedEnrolmentReply.notSetUpText)
        }
        let bodyData = try JsonValue.object(fields).toJsonData()
        let body = String(decoding: bodyData, as: UTF8.self)
        let response = try await http.send(
            method: "POST",
            url: "\(base)/v1/enrol",
            headers: [("content-type", GatewayHttpReplyConstants.jsonContentType)],
            body: body
        )
        return try HostedEnrolmentReply.parse(status: response.status, text: response.body, control: control)
    }

    private func cancelStateWaiter(id: UInt64) {
        if let waiter = stateWaiters.removeValue(forKey: id) {
            waiter.continuation.resume()
        }
    }

    private func cancelRouteWaiter(id: UInt64) {
        if let waiter = routeWaiters.removeValue(forKey: id) {
            waiter.continuation.resume()
        }
    }
}
