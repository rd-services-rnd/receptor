import Network
import ReceptorCore
import Synchronization

protocol PhotoNetworkChecking: Sendable {
    func readState() -> PhotoNetworkState
}

final class SystemPhotoNetworkCheck: PhotoNetworkChecking, @unchecked Sendable {
    private let monitor = NWPathMonitor()
    private let state = Mutex(PhotoNetworkState(isSatisfied: false, isWifi: false, isConstrained: true, isExpensive: false))

    init() {
        monitor.pathUpdateHandler = { [weak self] path in
            self?.state.withLock {
                $0 = PhotoNetworkState(
                    isSatisfied: path.status == .satisfied, isWifi: path.usesInterfaceType(.wifi),
                    isConstrained: path.isConstrained, isExpensive: path.isExpensive
                )
            }
        }
        monitor.start(queue: .global(qos: .utility))
    }

    deinit { monitor.cancel() }

    func readState() -> PhotoNetworkState {
        state.withLock { $0 }
    }
}
