public struct PhoneAgent: Decodable, Equatable, Hashable, Sendable {
    public enum State: String, Decodable, Sendable {
        case signedIn = "signed_in"
        case signedOut = "signed_out"
    }

    public let id: String
    public let appHost: String?
    public let state: State
    public let phones: [AgentPhone]

    public init(id: String, appHost: String?, state: State, phones: [AgentPhone]) {
        self.id = id
        self.appHost = appHost
        self.state = state
        self.phones = phones
    }

    var activePhones: [AgentPhone] {
        phones.filter { !$0.isSignedOut }
    }
}

public struct AgentPhone: Decodable, Equatable, Hashable, Identifiable, Sendable {
    public let device: String
    public let name: String
    public let lastSeenAtMs: Int64?
    public let isThisPhone: Bool
    public let isSignedOut: Bool
    public let mayBeReplaced: Bool

    public var id: String { device }

    public init(
        device: String,
        name: String,
        lastSeenAtMs: Int64?,
        isThisPhone: Bool = false,
        isSignedOut: Bool = false,
        mayBeReplaced: Bool = false
    ) {
        self.device = device
        self.name = name
        self.lastSeenAtMs = lastSeenAtMs
        self.isThisPhone = isThisPhone
        self.isSignedOut = isSignedOut
        self.mayBeReplaced = mayBeReplaced
    }
}

struct PhoneAgentList: Decodable {
    let agents: [PhoneAgent]
}

public struct PhoneAdditionTicket: Decodable, Equatable, Sendable {
    public let ticket: String
    public let authorizeQuery: String

    public init(ticket: String, authorizeQuery: String) {
        self.ticket = ticket
        self.authorizeQuery = authorizeQuery
    }
}

struct AddedPhone: Decodable {
    let device: String
}
