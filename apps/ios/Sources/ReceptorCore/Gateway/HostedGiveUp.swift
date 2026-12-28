import Foundation

public struct HostedGiveUpReport: Equatable, Hashable, Sendable {
    public enum Result: String, CaseIterable, Sendable, Equatable {
        case done = "done"
        case failed = "failed"
    }

    public static let atKey = "hosted_give_up_at"
    public static let requestKey = "hosted_give_up_request"
    public static let resultKey = "hosted_give_up_result"
    public static let seenAtKey = "hosted_give_up_seen_at"
    public static let requestBytes = 16

    private static let requestTokenLength = 22

    public let atMs: Int64
    public let request: String?
    public let result: Result

    public init(atMs: Int64, request: String?, result: Result) {
        self.atMs = atMs
        self.request = request
        self.result = result
    }

    public func isSeen(by seenAtMs: Int64?) -> Bool {
        seenAtMs == atMs
    }

    public func toStored() -> String {
        if let request {
            return "\(atMs) \(result.rawValue) \(request)"
        }
        return "\(atMs) \(result.rawValue)"
    }

    public static func parseRequest(_ value: String?) -> String? {
        guard let value else {
            return nil
        }
        let bytes = Array(value.utf8)
        guard bytes.count == requestTokenLength else {
            return nil
        }
        let isValid = bytes.allSatisfy { byte in
            (byte >= 0x41 && byte <= 0x5a)
                || (byte >= 0x61 && byte <= 0x7a)
                || (byte >= 0x30 && byte <= 0x39)
                || byte == 0x5f
                || byte == 0x2d
        }
        return isValid ? value : nil
    }

    public static func parseStored(_ value: String?) -> HostedGiveUpReport? {
        guard let value else {
            return nil
        }
        let parts = value.split(separator: " ", omittingEmptySubsequences: false).map(String.init)
        guard parts.count == 2 || parts.count == 3 else {
            return nil
        }
        let rawRequest = parts.count == 3 ? parts[2] : nil
        guard let report = parse(at: parts[0], request: rawRequest, result: parts[1]) else {
            return nil
        }
        if parts.count == 3 && report.request == nil {
            return nil
        }
        return report
    }

    public static func parse(at: String?, request: String?, result: String?) -> HostedGiveUpReport? {
        guard let at,
              let atMs = Int64(at),
              let result,
              let parsed = Result(rawValue: result) else {
            return nil
        }
        return HostedGiveUpReport(atMs: atMs, request: parseRequest(request), result: parsed)
    }
}

public struct HostedGiveUpAsk: Equatable, Hashable, Sendable {
    public let request: String
    public let atMs: Int64

    public init(request: String, atMs: Int64) {
        self.request = request
        self.atMs = atMs
    }

    public func toStored() -> String {
        "\(request) \(atMs)"
    }

    public static func parse(_ value: String?) -> HostedGiveUpAsk? {
        guard let value else {
            return nil
        }
        let parts = value.split(separator: " ", omittingEmptySubsequences: false).map(String.init)
        guard parts.count == 2,
              let request = HostedGiveUpReport.parseRequest(parts[0]),
              let atMs = Int64(parts[1]) else {
            return nil
        }
        return HostedGiveUpAsk(request: request, atMs: atMs)
    }
}

public enum HostedGiveUpDecision: Equatable, Sendable {
    case unchanged
    case ownerGaveUp(atMs: Int64)
    case ownerGiveUpFailed(atMs: Int64)
    case givenUpWithoutOwner(atMs: Int64)
    case seen(atMs: Int64)

    public static let notAskedOutcome = "not asked by the owner"
    public static let pendingLimitMs: Int64 = 10 * 60_000

    public static func isPending(ask: HostedGiveUpAsk?, nowMs: Int64) -> Bool {
        guard let ask else {
            return false
        }
        return nowMs - ask.atMs < pendingLimitMs
    }

    public static func decide(
        report: HostedGiveUpReport?,
        ask: HostedGiveUpAsk?,
        seenAtMs: Int64?
    ) -> HostedGiveUpDecision {
        guard let report, !report.isSeen(by: seenAtMs) else {
            return .unchanged
        }
        let isOwners = ask != nil && report.request == ask?.request
        switch report.result {
        case .done:
            return isOwners ? .ownerGaveUp(atMs: report.atMs) : .givenUpWithoutOwner(atMs: report.atMs)
        case .failed:
            return isOwners ? .ownerGiveUpFailed(atMs: report.atMs) : .seen(atMs: report.atMs)
        }
    }
}
