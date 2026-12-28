import ReceptorCore
import ReceptorProtocol

enum ActivityOutcome {
    static let declined = CommandAskAnswer.declined.auditOutcome
    static let otherNote = "Didn’t finish"

    static func toNote(_ outcome: String) -> String {
        if outcome == declined {
            return "Declined"
        }
        if outcome == OAuthTokenRefusal.unknownToken.outcome || outcome == OAuthTokenRefusal.otherAddress("").outcome {
            return "Refused"
        }
        guard let code = ExitCode.find(protocolName: outcome.uppercased()) else {
            return otherNote
        }
        return toNote(code)
    }

    private static func toNote(_ code: ExitCode) -> String {
        switch code {
        case .ok: "Done"
        case .failed: "Failed"
        case .denied: "Refused"
        case .unavailable: "Not available"
        case .timeout: "No answer in time"
        case .usage: "Wrong command"
        case .retryLater: "Try again later"
        case .software: otherNote
        }
    }
}
