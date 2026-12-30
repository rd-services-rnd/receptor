public enum OwnerRequestTimes {
    public static let openMs: Int64 = 24 * 3_600_000
    public static let quietAfterDeclineMs: Int64 = 3_600_000
}

public protocol OwnerRequest: Identifiable {
    var id: String { get }
    var connectionId: String { get }
    var expiresAtMs: Int64 { get }
    var answeredAtMs: Int64? { get }
    var isAnswered: Bool { get }
    var isDeclined: Bool { get }
}

extension OwnerRequest {
    public func isOpen(nowMs: Int64) -> Bool {
        !isAnswered && nowMs < expiresAtMs
    }

    public func isQuieting(nowMs: Int64) -> Bool {
        guard isDeclined, let answeredAtMs else {
            return false
        }
        return nowMs < answeredAtMs + OwnerRequestTimes.quietAfterDeclineMs
    }
}

extension Array where Element: OwnerRequest {
    public func listOpen(nowMs: Int64) -> [Element] {
        filter { $0.isOpen(nowMs: nowMs) }
    }

    public func adding(_ request: Element, nowMs: Int64) -> [Element] {
        filter { nowMs < $0.expiresAtMs || $0.isQuieting(nowMs: nowMs) } + [request]
    }
}

public enum OwnerRequestRefusals {
    private static let carryOn = "Carry on without it, and don't ask again for an hour."

    public static func buildDeclined(_ message: String) -> CommandFailure {
        Reasons.fail(.declined, message, hint: carryOn)
    }

    static func buildPaused(notAsked: String, ownWay: String) -> CommandFailure {
        Reasons.fail(
            .declined,
            "Your last request was turned down, so requests are paused for up to an hour. \(notAsked)",
            hint: "\(carryOn) \(ownWay)"
        )
    }

    public static func buildBusy() -> CommandFailure {
        Reasons.fail(.busy, "Your last request is still waiting on the phone.", hint: "Wait for an answer to it first.")
    }
}
