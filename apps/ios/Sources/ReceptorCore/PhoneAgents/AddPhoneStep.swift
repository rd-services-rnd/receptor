import ReceptorProtocol

public struct AddPhoneChoice: Equatable, Hashable, Sendable {
    public let app: ConnectApp
    public let agentId: String
    public let others: [AgentPhone]

    public init(app: ConnectApp, agentId: String, others: [AgentPhone]) {
        self.app = app
        self.agentId = agentId
        self.others = others.filter(\.mayBeReplaced) + others.filter { !$0.mayBeReplaced }
    }

    public var isReplaceFirst: Bool {
        !possiblyThisPhone.isEmpty
    }

    public var possiblyThisPhone: [AgentPhone] {
        others.filter(\.mayBeReplaced)
    }

    public var offersAList: Bool {
        others.count > 1 && !isReplaceFirst
    }

    public var onlyOther: AgentPhone? {
        others.count == 1 ? others.first : nil
    }
}

public enum AddPhoneStep: Equatable, Sendable {
    case isHere
    case choose(AddPhoneChoice)
    case connectAgain
    case notAdded
    case unclear
    case unsupported
    case failed

    public static func decide(_ answer: PhoneAgentsAnswer<[PhoneAgent]>, app: ConnectApp) -> AddPhoneStep {
        switch answer {
        case .done(let agents): decide(agents.filter { $0.appHost != nil && $0.appHost == app.host }, app: app)
        case .unsupported: .unsupported
        case .refused, .lost: .failed
        }
    }

    private static func decide(_ agents: [PhoneAgent], app: ConnectApp) -> AddPhoneStep {
        let signedIn = agents.filter { $0.state == .signedIn }
        if signedIn.contains(where: { $0.activePhones.contains(where: \.isThisPhone) }) {
            return .isHere
        }
        guard let agent = signedIn.first else {
            return agents.isEmpty ? .notAdded : .connectAgain
        }
        guard signedIn.count == 1 else {
            return .unclear
        }
        return .choose(AddPhoneChoice(app: app, agentId: agent.id, others: agent.phones.filter { !$0.isThisPhone }))
    }
}
