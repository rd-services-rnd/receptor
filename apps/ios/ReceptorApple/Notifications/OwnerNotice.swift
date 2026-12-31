import ReceptorCore

protocol OwnerNotice: Sendable {
    static var failure: AppLogEvent { get }
    var id: String { get }
    var threadId: String { get }
    var title: String { get }
    var body: String { get }
    var isSilent: Bool { get }
}

extension OwnerNotice {
    var isSilent: Bool { false }
}

struct PermissionNotice: Equatable, OwnerNotice {
    static let failure = AppLogEvent.permissionNoticeNotPosted
    static let threadId = "permission-requests"

    let id: String
    let title: String
    let body: String

    var threadId: String {
        Self.threadId
    }

    static func build(_ request: PermissionRequest, agentName: String) -> PermissionNotice {
        PermissionNotice(
            id: request.id,
            title: NoticeText.buildAccessTitle(agentName: agentName),
            body: NoticeText.accessLine
        )
    }
}
