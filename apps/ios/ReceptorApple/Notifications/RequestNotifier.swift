import SwiftUI
import UserNotifications

extension EnvironmentValues {
    @Entry var requestNotifier: RequestNotifier?
}

@MainActor
final class RequestNotifier: NSObject, UNUserNotificationCenterDelegate {
    private let center = UNUserNotificationCenter.current()
    var onFileRequestTap: (@MainActor (String) -> Void)?
    var onProblemTap: (@MainActor () -> Void)?

    func register() {
        center.delegate = self
    }

    func findPermission() async -> NoticePermission {
        await center.findPermission()
    }

    static func shouldAskOnOpening(hasAgents: Bool, isWelcomeShown: Bool) -> Bool {
        hasAgents && !isWelcomeShown
    }

    func askPermissionIfUndecided() async {
        guard await findPermission() == .notAsked else {
            return
        }
        do {
            _ = try await center.requestAuthorization(options: .receptor)
        } catch {
            AppLog.record(.notificationPermissionFailed)
        }
    }

    func post(_ notice: RequestNotice) async {
        let content = UNMutableNotificationContent.build(title: notice.title, body: notice.body, threadId: RequestNotice.threadId)
        await add(content, id: notice.id, failure: .requestNoticeNotPosted)
    }

    func post(_ notice: FileNotice) async {
        let content = UNMutableNotificationContent.build(title: notice.title, body: notice.body, threadId: notice.threadId)
        await add(content, id: notice.id, failure: .fileNoticeNotPosted)
    }

    func removeRequestNotices() {
        center.getDeliveredNotifications { delivered in
            let ids = delivered
                .filter { $0.request.content.threadIdentifier == RequestNotice.threadId }
                .map(\.request.identifier)
            UNUserNotificationCenter.current().removeDeliveredNotifications(withIdentifiers: ids)
        }
    }

    func removeFileRequestNotice(id: String) {
        center.removeDeliveredNotifications(withIdentifiers: [id])
    }

    private func add(_ content: UNMutableNotificationContent, id: String, failure: AppLogEvent) async {
        do {
            try await center.add(UNNotificationRequest(identifier: id, content: content, trigger: nil))
        } catch {
            AppLog.record(failure)
        }
    }

    private func handleTap(threadId: String, id: String) {
        switch threadId {
        case FileNotice.requestThreadId: onFileRequestTap?(id)
        case ProblemNotice.threadId: onProblemTap?()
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
