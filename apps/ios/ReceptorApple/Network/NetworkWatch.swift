import Foundation
import Network
import ReceptorCore

final class NetworkWatch: @unchecked Sendable {
    private let monitor = NWPathMonitor()
    private let queue = DispatchQueue(label: StorageNames.keychainService + ".network")
    private var previous: NetworkPath?
    private var lastPath: ConnectionEvent.Kind?

    func start(onSignal: @escaping @MainActor @Sendable (NetworkSignal) -> Void) {
        monitor.pathUpdateHandler = { [weak self] path in
            guard let self else {
                return
            }
            let current = NetworkPath(
                isSatisfied: path.status == .satisfied,
                interfaceNames: Set(path.availableInterfaces.map(\.name))
            )
            let event = ConnectionEvent.path(
                isWorking: current.isSatisfied,
                wifi: path.usesInterfaceType(.wifi),
                mobile: path.usesInterfaceType(.cellular),
                other: path.usesInterfaceType(.other) || path.usesInterfaceType(.wiredEthernet)
            )
            if event != lastPath {
                lastPath = event
                ConnectionLog.shared.record(event)
            }
            let signal = NetworkPathChange.findSignal(previous: previous, current: current)
            previous = current
            Task { @MainActor in onSignal(signal) }
        }
        monitor.start(queue: queue)
    }
}
