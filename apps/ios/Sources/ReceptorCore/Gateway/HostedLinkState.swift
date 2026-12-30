import Foundation

public enum HostedLinkState: Equatable, Sendable {
    case off
    case connecting
    case asleep(host: String, isLinked: Bool)
    case failed(message: String, isSignInRefused: Bool = false)
    case givenUp

    public enum ConnectionStatus: Sendable {
        case connected, connecting, disconnected
    }

    public var connectionStatus: ConnectionStatus? {
        switch self {
        case .asleep: .connected
        case .connecting: .connecting
        case .failed: .disconnected
        case .off, .givenUp: nil
        }
    }

    public func toHeartbeatState() -> String {
        switch self {
        case .off:
            HostedHeartbeatState.off
        case .connecting:
            HostedHeartbeatState.connecting
        case .asleep(_, let isLinked):
            isLinked ? HostedHeartbeatState.asleep : HostedHeartbeatState.notLinked
        case .failed:
            HostedHeartbeatState.failed
        case .givenUp:
            HostedHeartbeatState.givenUp
        }
    }
}
