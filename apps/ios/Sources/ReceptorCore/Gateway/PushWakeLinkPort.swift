import Foundation

public protocol PushWakeLinkPort: Sendable {
    func connect(wakeId: String?) async
    func canCloseIdleConnection() async -> Bool
    func close(code: Int, reason: String, historyReason: ConnectionEvent.Reason) async
    func cancelActiveRequests() async
    func notifyOwnerForApproval(requestId: String) async
}
