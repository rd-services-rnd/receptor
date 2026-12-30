import Foundation

public struct ConnectionEvent: Codable, Sendable, Equatable {
    public enum LastStop: String, CaseIterable, Codable, Sendable {
        case firstStart = "first_start", updated, stoppedByOwner = "stopped_by_owner", stoppedBySystem = "stopped_by_system", lowMemory = "low_memory", crash, notResponding = "not_responding", unknown
    }

    public enum Reason: String, CaseIterable, Codable, Sendable {
        case replaced, signedOut = "signed_out", networkLost = "network_lost", relayClosed = "relay_closed", failed, paused, backgrounded, stopped
    }

    public enum Network: String, CaseIterable, Codable, Sendable {
        case wifi, mobile, vpn, other, none
    }

    public enum Route: String, CaseIterable, Codable, Sendable {
        case mcp, signIn = "sign_in", token, activity, health, controls, file
    }

    public enum Outcome: String, CaseIterable, Codable, Sendable {
        case ok, failed, timedOut = "timed_out", unreachable
    }

    public enum Work: String, CaseIterable, Codable, Sendable {
        case running, waitingForApproval = "waiting_for_approval", finished
    }

    public enum Renewal: String, CaseIterable, Codable, Sendable {
        case started, finished, refused, interrupted
    }

    public enum BackgroundTaskState: String, Codable, Sendable {
        case started, refused, ended
    }

    public enum Wake: String, CaseIterable, Codable, Sendable {
        case pushReceived = "push_received", connected, notConnected = "not_connected", backgroundTimeEnded = "background_time_ended"
    }

    public struct RequestId: Codable, Sendable, Equatable {
        public let value: String

        init?(_ value: String) {
            guard GatewayRequestId.isWellFormed(value) else { return nil }
            self.value = value
        }

        public init(from decoder: Decoder) throws {
            let container = try decoder.singleValueContainer()
            guard let id = Self(try container.decode(String.self)) else {
                throw DecodingError.dataCorruptedError(in: container, debugDescription: "Invalid gateway request ID")
            }
            self = id
        }

        public func encode(to encoder: Encoder) throws {
            var container = encoder.singleValueContainer()
            try container.encode(value)
        }
    }

    public enum Kind: Sendable, Equatable {
        case processStarted(lastStop: LastStop)
        case socketOpened(clockSkewMs: Int64?)
        case socketClosed(reason: Reason, closeCode: Int?, lastedMs: Int64)
        case networkChanged(network: Network, isWorking: Bool)
        case requestArrived(requestId: RequestId?, route: Route)
        case replyStarted(requestId: RequestId?, afterMs: Int64)
        case replyEnded(requestId: RequestId?, durationMs: Int64, outcome: Outcome)
        case requestCancelled(requestId: RequestId?, afterMs: Int64)
        case workChanged(requestId: RequestId?, work: Work)
        case signInRenewal(renewal: Renewal)
        case backgroundTask(state: BackgroundTaskState, remainingMs: Int64? = nil)
        case replyConfirmation(requestId: RequestId?, confirmed: Bool, afterMs: Int64)
        case wakeChanged(wake: Wake, afterMs: Int64, tries: Int? = nil, push: PushReceipt? = nil)
    }

    private enum Name: String, Codable {
        case processStarted = "process_started"
        case socketOpened = "socket_opened"
        case socketClosed = "socket_closed"
        case networkChanged = "network_changed"
        case requestArrived = "request_arrived"
        case replyStarted = "reply_started"
        case replyEnded = "reply_ended"
        case requestCancelled = "request_cancelled"
        case workChanged = "work_changed"
        case signInRenewal = "sign_in_renewal"
        case backgroundTask = "background_task"
        case replyConfirmation = "reply_confirmation"
        case wakeChanged = "wake_changed"
    }

    private enum Field: CodingKey {
        case event, atMs, lastStop, clockSkewMs, reason, closeCode, lastedMs, network, isWorking
        case requestId, route, afterMs, durationMs, outcome, work, renewal, wake, state, remainingMs, confirmed, tries
    }

    public let atMs: Int64
    public let event: Kind

    public init(atMs: Int64, event: Kind) {
        self.atMs = atMs
        self.event = event
    }

    public init(from decoder: Decoder) throws {
        let fields = try decoder.container(keyedBy: Field.self)
        atMs = try fields.decode(Int64.self, forKey: .atMs)
        switch try fields.decode(Name.self, forKey: .event) {
        case .processStarted:
            event = .processStarted(
                lastStop: try fields.decode(LastStop.self, forKey: .lastStop)
            )
        case .socketOpened:
            event = .socketOpened(
                clockSkewMs: try fields.decode(Int64?.self, forKey: .clockSkewMs)
            )
        case .socketClosed:
            event = .socketClosed(
                reason: try fields.decode(Reason.self, forKey: .reason),
                closeCode: try fields.decode(Int?.self, forKey: .closeCode),
                lastedMs: try fields.decode(Int64.self, forKey: .lastedMs)
            )
        case .networkChanged:
            event = .networkChanged(
                network: try fields.decode(Network.self, forKey: .network),
                isWorking: try fields.decode(Bool.self, forKey: .isWorking)
            )
        case .requestArrived:
            event = .requestArrived(
                requestId: try fields.decode(RequestId?.self, forKey: .requestId),
                route: try fields.decode(Route.self, forKey: .route)
            )
        case .replyStarted:
            event = .replyStarted(
                requestId: try fields.decode(RequestId?.self, forKey: .requestId),
                afterMs: try fields.decode(Int64.self, forKey: .afterMs)
            )
        case .replyEnded:
            event = .replyEnded(
                requestId: try fields.decode(RequestId?.self, forKey: .requestId),
                durationMs: try fields.decode(Int64.self, forKey: .durationMs),
                outcome: try fields.decode(Outcome.self, forKey: .outcome)
            )
        case .requestCancelled:
            event = .requestCancelled(
                requestId: try fields.decode(RequestId?.self, forKey: .requestId),
                afterMs: try fields.decode(Int64.self, forKey: .afterMs)
            )
        case .workChanged:
            event = .workChanged(
                requestId: try fields.decode(RequestId?.self, forKey: .requestId),
                work: try fields.decode(Work.self, forKey: .work)
            )
        case .signInRenewal:
            event = .signInRenewal(
                renewal: try fields.decode(Renewal.self, forKey: .renewal)
            )
        case .backgroundTask:
            event = .backgroundTask(
                state: try fields.decode(BackgroundTaskState.self, forKey: .state),
                remainingMs: try fields.decodeIfPresent(Int64.self, forKey: .remainingMs)
            )
        case .replyConfirmation:
            event = .replyConfirmation(
                requestId: try fields.decode(RequestId?.self, forKey: .requestId),
                confirmed: try fields.decode(Bool.self, forKey: .confirmed),
                afterMs: try fields.decode(Int64.self, forKey: .afterMs)
            )
        case .wakeChanged:
            let wake = try fields.decode(Wake.self, forKey: .wake)
            let push = wake == .pushReceived ? try PushReceipt(from: decoder) : nil
            event = .wakeChanged(
                wake: wake,
                afterMs: try fields.decode(Int64.self, forKey: .afterMs),
                tries: try fields.decodeIfPresent(Int.self, forKey: .tries),
                push: push?.isEmpty == true ? nil : push
            )
        }
    }

    public func encode(to encoder: Encoder) throws {
        try encode(to: encoder, includeWakeDelay: true)
    }

    public func encode(to encoder: Encoder, includeWakeDelay: Bool) throws {
        var fields = encoder.container(keyedBy: Field.self)
        try fields.encode(atMs, forKey: .atMs)
        switch event {
        case let .processStarted(lastStop):
            try fields.encode(Name.processStarted, forKey: .event)
            try fields.encode(lastStop, forKey: .lastStop)
        case let .socketOpened(clockSkewMs):
            try fields.encode(Name.socketOpened, forKey: .event)
            try fields.encode(clockSkewMs, forKey: .clockSkewMs)
        case let .socketClosed(reason, closeCode, lastedMs):
            try fields.encode(Name.socketClosed, forKey: .event)
            try fields.encode(reason, forKey: .reason)
            try fields.encode(closeCode, forKey: .closeCode)
            try fields.encode(lastedMs, forKey: .lastedMs)
        case let .networkChanged(network, isWorking):
            try fields.encode(Name.networkChanged, forKey: .event)
            try fields.encode(network, forKey: .network)
            try fields.encode(isWorking, forKey: .isWorking)
        case let .requestArrived(requestId, route):
            try fields.encode(Name.requestArrived, forKey: .event)
            try fields.encode(requestId, forKey: .requestId)
            try fields.encode(route, forKey: .route)
        case let .replyStarted(requestId, afterMs):
            try fields.encode(Name.replyStarted, forKey: .event)
            try fields.encode(requestId, forKey: .requestId)
            try fields.encode(afterMs, forKey: .afterMs)
        case let .replyEnded(requestId, durationMs, outcome):
            try fields.encode(Name.replyEnded, forKey: .event)
            try fields.encode(requestId, forKey: .requestId)
            try fields.encode(durationMs, forKey: .durationMs)
            try fields.encode(outcome, forKey: .outcome)
        case let .requestCancelled(requestId, afterMs):
            try fields.encode(Name.requestCancelled, forKey: .event)
            try fields.encode(requestId, forKey: .requestId)
            try fields.encode(afterMs, forKey: .afterMs)
        case let .workChanged(requestId, work):
            try fields.encode(Name.workChanged, forKey: .event)
            try fields.encode(requestId, forKey: .requestId)
            try fields.encode(work, forKey: .work)
        case let .signInRenewal(renewal):
            try fields.encode(Name.signInRenewal, forKey: .event)
            try fields.encode(renewal, forKey: .renewal)
        case let .backgroundTask(state, remainingMs):
            try fields.encode(Name.backgroundTask, forKey: .event)
            try fields.encode(state, forKey: .state)
            try fields.encodeIfPresent(remainingMs, forKey: .remainingMs)
        case let .replyConfirmation(requestId, confirmed, afterMs):
            try fields.encode(Name.replyConfirmation, forKey: .event)
            try fields.encode(requestId, forKey: .requestId)
            try fields.encode(confirmed, forKey: .confirmed)
            try fields.encode(afterMs, forKey: .afterMs)
        case let .wakeChanged(wake, afterMs, tries, push):
            try fields.encode(Name.wakeChanged, forKey: .event)
            try fields.encode(wake, forKey: .wake)
            if includeWakeDelay { try fields.encode(afterMs, forKey: .afterMs) }
            try fields.encodeIfPresent(tries, forKey: .tries)
            try push?.encode(to: encoder)
        }
    }
}

public typealias ConnectionRecorder = @Sendable (ConnectionEvent.Kind) -> Void
