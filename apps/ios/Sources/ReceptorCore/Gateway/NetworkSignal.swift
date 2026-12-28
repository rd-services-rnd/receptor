import Foundation

public enum NetworkSignal: Sendable, Equatable {
    case none
    case retry
    case reconnect
}

public final class NetworkChangeTracker: @unchecked Sendable {
    private let lock = NSLock()
    private var hasSeenNetwork = false
    private var currentHandle: Int64?
    private var isValidated = false

    public init() {}

    public func onAvailable(handle: Int64) -> NetworkSignal {
        lock.withLock {
            if currentHandle == handle {
                return .none
            }
            let signal: NetworkSignal = hasSeenNetwork ? .reconnect : .retry
            hasSeenNetwork = true
            currentHandle = handle
            isValidated = false
            return signal
        }
    }

    public func onCapabilitiesChanged(handle: Int64, isNowValidated: Bool) -> NetworkSignal {
        lock.withLock {
            if currentHandle != handle {
                let signal: NetworkSignal
                if hasSeenNetwork {
                    signal = .reconnect
                } else if isNowValidated {
                    signal = .retry
                } else {
                    signal = .none
                }
                hasSeenNetwork = true
                currentHandle = handle
                isValidated = isNowValidated
                return signal
            }
            let becameValidated = !isValidated && isNowValidated
            isValidated = isNowValidated
            return becameValidated ? .retry : .none
        }
    }

    public func onLost(handle: Int64) -> NetworkSignal {
        lock.withLock {
            hasSeenNetwork = true
            if currentHandle == handle {
                currentHandle = nil
                isValidated = false
            }
            return .none
        }
    }
}
