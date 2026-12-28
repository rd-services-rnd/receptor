public enum DoctorCheck: String, Sendable, Equatable, CaseIterable {
    case ios = "ios"
    case link = "receptor.link"
    case backgroundRefresh = "receptor.background_refresh"
    case lowPower = "low_power"
    case notifications = "notifications"
    case approval = "approval"
    case iosAccess = "ios_access"
    case activity = "activity"
}

public enum DoctorStatus: String, Sendable, Equatable, CaseIterable {
    case ok = "ok"
    case attention = "attention"
    case problem = "problem"
    case unknown = "unknown"
}

public struct DoctorFinding: Sendable, Equatable {
    public let check: DoctorCheck
    public let status: DoctorStatus
    public let detail: String
    public let advice: String?

    init(_ check: DoctorCheck, _ status: DoctorStatus, _ detail: String, advice: String? = nil) {
        self.check = check
        self.status = status
        self.detail = detail
        self.advice = advice
    }
}
