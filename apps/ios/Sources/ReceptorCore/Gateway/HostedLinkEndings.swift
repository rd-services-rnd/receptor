import Foundation

extension HostedLink {
    public func sendConnectionEnded(_ ref: ConnectionRef) async {
        pendingEndings.insert(ref)
        await sendPendingEndings()
    }

    func sendPendingEndings() async {
        guard let session = activeSession else { return }
        while let ref = pendingEndings.popFirst() {
            do {
                try await session.send(.text(GatewayReply.buildConnectionEnded(ref)))
            } catch {
                pendingEndings.insert(ref)
                recordFailure("Could not report ended connection")
                return
            }
        }
    }
}
