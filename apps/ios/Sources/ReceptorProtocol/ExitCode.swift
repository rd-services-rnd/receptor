import Foundation

public enum ExitCode: Int, CaseIterable, Codable, Sendable, Equatable, Hashable {
    case ok = 0
    case failed = 1
    case usage = 2
    case unavailable = 69
    case software = 70
    case retryLater = 75
    case denied = 77
    case timeout = 124

    public var protocolName: String {
        switch self {
        case .ok: "OK"
        case .failed: "FAILED"
        case .usage: "USAGE"
        case .unavailable: "UNAVAILABLE"
        case .software: "SOFTWARE"
        case .retryLater: "RETRY_LATER"
        case .denied: "DENIED"
        case .timeout: "TIMEOUT"
        }
    }

    public static func find(protocolName: String) -> ExitCode? {
        allCases.first { $0.protocolName == protocolName }
    }
}
