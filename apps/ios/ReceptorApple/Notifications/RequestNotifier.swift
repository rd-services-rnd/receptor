import SwiftUI
import UserNotifications

extension EnvironmentValues {
    @Entry var requestNotifier: RequestNotifier?
}

@MainActor
final class RequestNotifier: NSObject, UNUserNotificationCenterDelegate {
    private let center = UNUserNotificationCenter.current()
    var onFileRequestTap: (@MainActor (String) -> Void)?
    var onPermissionRequestTap: (@MainActor (String) -> Void)?
    var onProblemTap: (@MainActor () -> Void)?
    var onConnectedTap: (@MainActor (String) -> Void)?

    func register() {
        center.delegate = self
    }

    func askPermissionIfUndecided() async {
        guard await center.findPermission() == .notAsked else {
            return
        }
        do {
            _ = try await center.requestAuthorization(options: .receptor)
        } catch {
            AppLog.record(.notificationPermissionFailed)
        }
    }

    func canPost() async -> Bool {
        await center.findPermission() == .allowed
    }

    func post<Notice: OwnerNotice>(_ notice: Notice) async {
        let content = UNMutableNotificationContent.build(title: notice.title, body: notice.body, threadId: notice.threadId)
        if notice.isSilent {
            content.sound = nil
        }
        do {
            try await center.add(UNNotificationRequest(identifier: notice.id, content: content, trigger: nil))
        } catch {
            AppLog.record(Notice.failure)
        }
    }

    func removeNotices(threadId: String) {
        center.getDeliveredNotifications { delivered in
            let ids = delivered
                .filter { $0.request.content.threadIdentifier == threadId }
                .map(\.request.identifier)
            UNUserNotificationCenter.current().removeDeliveredNotifications(withIdentifiers: ids)
        }
    }

    func removeNotice(id: String) {
        center.removeDeliveredNotifications(withIdentifiers: [id])
    }

    var isBlocked: @MainActor () -> Bool = { false }

    func handleTap(threadId: String, id: String) {
        guard !isBlocked() else { return }
        switch threadId {
        case FileNotice.requestThreadId: onFileRequestTap?(id)
        case PermissionNotice.threadId: onPermissionRequestTap?(id)
        case ProblemNotice.threadId: onProblemTap?()
        case ConnectedNotice.threadId: onConnectedTap?(id)
        default: return
        }
    }

    nonisolated func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        didReceive response: UNNotificationResponse,
        withCompletionHandler completionHandler: @escaping @Sendable () -> Void
    ) {
        let request = response.notification.request
        let id = request.identifier
        let threadId = request.content.threadIdentifier
        Task { @MainActor in
            handleTap(threadId: threadId, id: id)
            completionHandler()
        }
    }

    nonisolated func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        willPresent notification: UNNotification,
        withCompletionHandler completionHandler: @escaping @Sendable (UNNotificationPresentationOptions) -> Void
    ) {
        let isPassive = notification.request.content.interruptionLevel == .passive
        Task { @MainActor in
            completionHandler(isPassive ? [.list] : [.banner, .list, .sound])
        }
    }
}
