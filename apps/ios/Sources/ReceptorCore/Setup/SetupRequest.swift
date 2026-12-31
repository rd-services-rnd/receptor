public enum SetupEnding: String, Codable, CaseIterable, Sendable {
    case ranOut = "ran-out"
    case refused = "refused"
    case wrongNumber = "wrong-number"
    case notFinished = "not-finished"
}

public struct SetupRequest: Codable, Equatable, Hashable, Sendable {
    public struct Approval: Codable, Equatable, Hashable, Sendable {
        public let connectionId: String
        public let grant: String
        public let atMs: Int64

        public init(connectionId: String, grant: String, atMs: Int64) {
            self.connectionId = connectionId
            self.grant = grant
            self.atMs = atMs
        }

        public func isSignedIn(_ connection: Connection?) -> Bool {
            connection?.id == connectionId && connection?.grant == grant && connection?.signedInAt != nil
        }
    }

    public enum State: Codable, Equatable, Hashable, Sendable {
        case open
        case approved(Approval)
        case connected(connectionId: String)
        case ended(SetupEnding)
    }

    public let id: String
    public let app: ConnectApp
    public let name: String
    public let addsThisPhone: Bool
    public let state: State

    private init(id: String, app: ConnectApp, name: String, addsThisPhone: Bool, state: State) {
        self.id = id
        self.app = app
        self.name = name
        self.addsThisPhone = addsThisPhone
        self.state = state
    }

    public static func open(id: String, app: ConnectApp, name: String, addsThisPhone: Bool = false) -> SetupRequest {
        SetupRequest(id: id, app: app, name: name, addsThisPhone: addsThisPhone, state: .open)
    }

    public var ending: SetupEnding? {
        guard case .ended(let ending) = state else { return nil }
        return ending
    }

    public var approval: Approval? {
        guard case .approved(let approval) = state else { return nil }
        return approval
    }

    public func approving(_ approval: Approval) -> SetupRequest {
        state == .open ? with(.approved(approval)) : self
    }

    public func ending(_ ending: SetupEnding) -> SetupRequest {
        switch state {
        case .open, .approved: with(.ended(ending))
        case .connected, .ended: self
        }
    }

    public func checking(isStillOpen: Bool, connection: Connection?, nowMs: Int64) -> SetupRequest {
        switch state {
        case .open:
            return isStillOpen ? self : with(.ended(.ranOut))
        case .approved(let approval):
            let completion = SignInCompletion.decide(
                ReadyConnections().findProgress(of: approval, connection: connection, addsThisPhone: addsThisPhone),
                approvedAtMs: approval.atMs,
                returnedAtMs: nowMs,
                nowMs: nowMs
            )
            return switch completion {
            case .finished: with(.connected(connectionId: approval.connectionId))
            case .unfinished: with(.ended(.notFinished))
            case .waiting: self
            }
        case .connected, .ended:
            return self
        }
    }

    private func with(_ state: State) -> SetupRequest {
        SetupRequest(id: id, app: app, name: name, addsThisPhone: addsThisPhone, state: state)
    }
}
