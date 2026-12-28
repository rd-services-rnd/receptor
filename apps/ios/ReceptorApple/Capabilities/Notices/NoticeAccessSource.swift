import ReceptorCore
import Synchronization
import UserNotifications

final class NoticeAccessSource: IosAccessSource {
    private let centre: any NoticeCentre
    private let known = Mutex(IosAccess.notAsked)

    init(centre: any NoticeCentre = UNUserNotificationCenter.current()) {
        self.centre = centre
    }

    func findAccess() -> IosAccess {
        known.withLock { $0 }
    }

    func askAccess() async -> IosAccess {
        do {
            _ = try await centre.requestAuthorization(options: .receptor)
        } catch {
            AppLog.record(.notificationPermissionFailed)
        }
        await refresh()
        return findAccess()
    }

    func refresh() async {
        let access: IosAccess = switch await centre.findPermission() {
        case .notAsked: .notAsked
        case .refused: .denied
        case .allowed: .granted
        }
        known.withLock { $0 = access }
    }
}
