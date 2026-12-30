public enum PhoneAgentsRefusal: String, CaseIterable, Sendable {
    case notLinked = "not_linked"
    case agentGone = "agent_gone"
    case signedOut = "signed_out"
    case alreadyAdded = "already_added"
    case unknownDevice = "unknown_device"
    case full
    case updateNeeded = "update_needed"
    case expired
    case notApproved = "not_approved"
    case offline
    case tryLater = "try_later"

    public var keepsTheTicket: Bool {
        self == .offline || self == .tryLater
    }
}

public enum PhoneAgentsConstants {
    public static let joinsAgentsField = "joinsAgents"
    public static let listPath = "/v1/phone/agents"
    public static let additionSuffix = "/addition"
    public static let finishSuffix = "/addition/finish"
    public static let replacesField = "replaces"
    public static let ticketField = "ticket"
    public static let locationField = "location"
    public static let refusalField = "error"
    public static let unsupportedStatus = 404
}
