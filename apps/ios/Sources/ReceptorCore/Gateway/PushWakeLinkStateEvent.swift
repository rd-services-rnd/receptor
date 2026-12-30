import Foundation

extension PushWakeEvent {
    public static func find(from state: HostedLinkState, phase: PushWakePhase) -> PushWakeEvent? {
        switch state {
        case .connecting:
            return nil
        case .asleep:
            return .webSocketConnected
        case .failed(_, isSignInRefused: true):
            return .signInRefused
        case .failed:
            return .webSocketDisconnected(closeCode: nil, isUnauthorized: false)
        case .givenUp:
            return .webSocketDisconnected(
                closeCode: PushWakeOpenWireNames.ProvisionalCloseCode.relayDeletedClose,
                isUnauthorized: false
            )
        case .off:
            guard phase == .closing else {
                return nil
            }
            return .webSocketDisconnected(closeCode: nil, isUnauthorized: false)
        }
    }
}
