import Foundation

public enum GatewayWebSocketEvent: Equatable, Sendable {
    case frame(GatewayFrame)
    case closed(code: Int?, reason: String?)
}

public enum GatewayWebSocketError: Error, Equatable, Sendable {
    case unauthorizedHandshake
    case dnsFailure
    case tlsFailure
    case timeout
    case unreachable
}

public protocol GatewayWebSocketSession: Sendable {
    var clockSkewMs: Int64? { get }
    var lostNetwork: Bool { get }
    func confirmFrames() async -> Bool
    func send(_ frame: GatewayFrame) async throws
    func receive() async throws -> GatewayWebSocketEvent?
    func close(code: Int, reason: String) async
}

public extension GatewayWebSocketSession {
    var clockSkewMs: Int64? { nil }
    var lostNetwork: Bool { false }
}

public protocol GatewayWebSocketPort: Sendable {
    func connect(
        url: String,
        headers: [(String, String)],
        pingIntervalMs: Int64
    ) async throws -> any GatewayWebSocketSession
}

public struct GatewayHttpResponse: Equatable, Sendable {
    public let status: Int
    public let body: String

    public init(status: Int, body: String) {
        self.status = status
        self.body = body
    }
}

public protocol GatewayHttpPort: Sendable {
    func send(
        method: String,
        url: String,
        headers: [(String, String)],
        body: String?
    ) async throws -> GatewayHttpResponse
}

public protocol GatewaySleeper: Sendable {
    func sleep(milliseconds: Int64) async throws
}

public struct SystemGatewaySleeper: GatewaySleeper {
    public init() {}

    public func sleep(milliseconds: Int64) async throws {
        try await Task.sleep(for: .milliseconds(milliseconds))
    }
}

public protocol GatewayEnrolmentStore: Sendable {
    func findEnrolment() async -> HostedEnrolment?
    func saveEnrolment(_ enrolment: HostedEnrolment?) async
    func findGiveUp() async -> HostedGiveUpReport?
    func forgetEnrolment(report: HostedGiveUpReport) async
    func saveGiveUp(_ report: HostedGiveUpReport) async
    func deleteGiveUp() async
}

public actor InMemoryEnrolmentStore: GatewayEnrolmentStore {
    private var enrolment: HostedEnrolment?
    private var giveUp: HostedGiveUpReport?

    public init(enrolment: HostedEnrolment? = nil, giveUp: HostedGiveUpReport? = nil) {
        self.enrolment = enrolment
        self.giveUp = giveUp
    }

    public func findEnrolment() async -> HostedEnrolment? {
        enrolment
    }

    public func saveEnrolment(_ enrolment: HostedEnrolment?) async {
        self.enrolment = enrolment
    }

    public func findGiveUp() async -> HostedGiveUpReport? {
        giveUp
    }

    public func forgetEnrolment(report: HostedGiveUpReport) async {
        enrolment = nil
        giveUp = report
    }

    public func saveGiveUp(_ report: HostedGiveUpReport) async {
        giveUp = report
    }

    public func deleteGiveUp() async {
        giveUp = nil
    }
}

public protocol GatewayBusyTracker: Sendable {
    func begin() async
    func end() async
}

public struct NoOpBusyTracker: GatewayBusyTracker {
    public init() {}

    public func begin() async {}
    public func end() async {}
}

public protocol GatewayRequestHandler: Sendable {
    func handle(
        request: GatewayInput.Request,
        phone: EnrolledPhone,
        exchange: GatewayExchange
    ) async throws
}
