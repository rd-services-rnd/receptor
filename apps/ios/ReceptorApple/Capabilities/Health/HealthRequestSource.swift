import ReceptorCore
import Synchronization

final class HealthRequestSource: IosAccessSource {
    private let permission: any HealthPermitting
    private let known = Mutex(IosAccess.asked)

    init(permission: any HealthPermitting = SystemHealthPermission()) {
        self.permission = permission
    }

    func findAccess() -> IosAccess {
        known.withLock { $0 }
    }

    func askAccess() async -> IosAccess {
        record(await permission.askAccess())
    }

    func refresh() async {
        _ = record(await permission.findAccess())
    }

    private func record(_ health: HealthAccess) -> IosAccess {
        let access: IosAccess = switch health {
        case .notOnDevice: .notOnDevice
        case .notAsked: .notAsked
        case .asked: .asked
        }
        known.withLock { $0 = access }
        return access
    }
}
