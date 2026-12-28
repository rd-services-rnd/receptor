struct StagedReplacement: Sendable {
    let connection: Connection
    let code: AuthCode
    let replacedGrant: String
}

public struct ReplacedSignIn: Sendable, Equatable {
    public let connectionId: String
    public let endedRef: ConnectionRef?

    public init(connectionId: String, endedRef: ConnectionRef?) {
        self.connectionId = connectionId
        self.endedRef = endedRef
    }

    static func build(old: Connection, new: Connection) -> ReplacedSignIn {
        ReplacedSignIn(connectionId: old.id, endedRef: old.clientId == new.clientId ? nil : old.hostedRef)
    }
}
