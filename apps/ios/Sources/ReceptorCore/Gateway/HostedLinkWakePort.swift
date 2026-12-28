import Foundation

public struct HostedLinkWakePort: PushWakeLinkPort {
    private let link: HostedLink
    private let gateway: GatewayLink
    private let notifyOwner: @Sendable (String) async -> Void

    public init(link: HostedLink, gateway: GatewayLink, notifyOwner: @escaping @Sendable (String) async -> Void) {
        self.link = link
        self.gateway = gateway
        self.notifyOwner = notifyOwner
    }

    public func connect(wakeId: String?) async {
        await link.start()
    }

    public func canCloseIdleConnection() async -> Bool {
        guard let session = await link.activeSession else { return true }
        _ = await session.confirmFrames()
        return await gateway.isIdle
    }

    public func close(code: Int, reason: String, historyReason: ConnectionEvent.Reason) async {
        await link.stop(closeCode: code, reason: reason, historyReason: historyReason)
    }

    public func cancelActiveRequests() async {
        await gateway.cancelAll()
    }

    public func notifyOwnerForApproval(requestId: String) async {
        await notifyOwner(requestId)
    }
}
