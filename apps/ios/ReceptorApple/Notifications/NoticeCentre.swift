import UserNotifications

enum NoticePermission: Equatable, Sendable {
    case notAsked
    case refused
    case allowed
}

extension UNAuthorizationOptions {
    static let receptor: UNAuthorizationOptions = [.alert, .sound, .badge]
}

protocol NoticeCentre: Sendable {
    func findPermission() async -> NoticePermission
    func requestAuthorization(options: UNAuthorizationOptions) async throws -> Bool
    func add(_ request: UNNotificationRequest) async throws
    func removePendingNotificationRequests(withIdentifiers identifiers: [String])
    func removeDeliveredNotifications(withIdentifiers identifiers: [String])
}

extension UNUserNotificationCenter: NoticeCentre {
    func findPermission() async -> NoticePermission {
        switch await notificationSettings().authorizationStatus {
        case .notDetermined: .notAsked
        case .denied: .refused
        case .authorized, .provisional, .ephemeral: .allowed
        @unknown default: .refused
        }
    }
}

extension UNMutableNotificationContent {
    static func build(title: String, body: String, threadId: String) -> UNMutableNotificationContent {
        let content = UNMutableNotificationContent()
        content.title = title
        content.body = body
        content.sound = .default
        content.threadIdentifier = threadId
        return content
    }

    static func buildQuiet(title: String, body: String, threadId: String) -> UNMutableNotificationContent {
        let content = build(title: title, body: body, threadId: threadId)
        content.sound = nil
        content.interruptionLevel = .passive
        return content
    }
}
