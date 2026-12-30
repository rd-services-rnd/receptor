public struct FinishedSignIn: Equatable, Sendable {
    public let id: String
    public let clientName: String
    public let pairedApp: ConnectApp?

    public init(id: String, clientName: String, pairedApp: ConnectApp?) {
        self.id = id
        self.clientName = clientName
        self.pairedApp = pairedApp
    }
}

public struct ConnectWait: Equatable, Sendable {
    public enum Progress: Equatable, Sendable {
        case waiting
        case showConnected
        case leave
    }

    public let app: ConnectApp
    private let earlierSignInId: String?
    private let earlierApprovalId: String?

    public init(app: ConnectApp, earlierSignInId: String?, earlierApprovalId: String?) {
        self.app = app
        self.earlierSignInId = earlierSignInId
        self.earlierApprovalId = earlierApprovalId
    }

    public func hasApproved(_ approvalId: String?) -> Bool {
        approvalId != nil && approvalId != earlierApprovalId
    }

    public func decide(finished: FinishedSignIn?) -> Progress {
        guard let finished, finished.id != earlierSignInId else {
            return .waiting
        }
        if finished.pairedApp == app {
            return .showConnected
        }
        return app == .other || ConnectApp.find(clientName: finished.clientName) == app ? .leave : .waiting
    }
}
