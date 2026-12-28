import Foundation

public struct NetworkPath: Sendable, Equatable {
    public let isSatisfied: Bool
    public let interfaceNames: Set<String>

    public init(isSatisfied: Bool, interfaceNames: Set<String>) {
        self.isSatisfied = isSatisfied
        self.interfaceNames = interfaceNames
    }
}

public enum NetworkPathChange {
    public static func findSignal(previous: NetworkPath?, current: NetworkPath) -> NetworkSignal {
        guard current.isSatisfied, let previous else {
            return .none
        }
        guard previous.isSatisfied else {
            return .retry
        }
        return previous.interfaceNames == current.interfaceNames ? .none : .reconnect
    }

    public static func toWakeEvent(_ signal: NetworkSignal) -> PushWakeEvent? {
        switch signal {
        case .none: nil
        case .retry: .networkSignal(isReconnect: false)
        case .reconnect: .networkSignal(isReconnect: true)
        }
    }
}
