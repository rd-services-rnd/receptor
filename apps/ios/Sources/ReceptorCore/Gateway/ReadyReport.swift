public enum ReadyReport: Equatable, Sendable {
    case ready(ConnectionRef)
    case unsupported
}

public struct ReadyConnections: Equatable, Sendable {
    private var refs: Set<ConnectionRef> = []
    private var areReported = true

    public init() {}

    public mutating func insert(_ ref: ConnectionRef) -> Bool {
        refs.insert(ref).inserted
    }

    public mutating func markUnsupported() {
        areReported = false
    }

    public func findProgress(of approval: SetupRequest.Approval, connection: Connection?, addsThisPhone: Bool) -> SignInProgress {
        guard approval.isSignedIn(connection), let connection, let signedInAtMs = connection.signedInAt else { return .approved }
        guard areReported, !addsThisPhone, let ref = connection.hostedRef else { return .connected }
        return refs.contains(ref) || connection.lastUsedAt > signedInAtMs ? .connected : .signedIn
    }
}
