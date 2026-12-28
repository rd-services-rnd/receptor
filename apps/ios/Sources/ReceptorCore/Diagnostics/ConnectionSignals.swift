import Foundation

extension ConnectionEvent {
    public static func path(isWorking: Bool, wifi: Bool, mobile: Bool, other: Bool) -> Kind {
        let network: Network = wifi ? .wifi : mobile ? .mobile : other || isWorking ? .other : .none
        return .networkChanged(network: network, isWorking: isWorking)
    }

    public static func clockSkewMs(dateHeader: String?, nowMs: Int64) -> Int64? {
        guard let dateHeader, dateHeader.utf8.count == 29 else { return nil }
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.timeZone = TimeZone(secondsFromGMT: 0)
        formatter.dateFormat = "EEE, dd MMM yyyy HH:mm:ss 'GMT'"
        guard let date = formatter.date(from: dateHeader) else { return nil }
        return Int64(date.timeIntervalSince1970 * 1000) - nowMs
    }
}

extension HostedLink {
    private static let replacedCloseCode = 4000

    static func remoteReason(code: Int?) -> ConnectionEvent.Reason {
        switch code {
        case replacedCloseCode: .replaced
        case relayDeletedCloseCode: .signedOut
        default: .relayClosed
        }
    }

    func cancelActiveSession(
        closeCode: Int = HostedLink.cancelledCloseCode,
        reason: String = HostedLink.cancelledCloseReason,
        historyReason: ConnectionEvent.Reason
    ) -> Task<Void, Never>? {
        if let session = activeSession {
            let receiving = activeSessionTask
            let cause: ConnectionEvent.Reason = switch reason {
            case PushWakeOpenWireNames.ProvisionalCloseReason.ownerPaused: .paused
            case PushWakeOpenWireNames.ProvisionalCloseReason.backgrounded,
                 PushWakeOpenWireNames.ProvisionalCloseReason.backgroundBudget: .backgrounded
            default: historyReason
            }
            recordClose(cause, code: closeCode)
            activeSession = nil
            return Task {
                await session.close(code: closeCode, reason: reason)
                receiving?.cancel()
            }
        }
        activeSessionTask?.cancel()
        return nil
    }

    func recordClose(_ reason: ConnectionEvent.Reason, code: Int? = nil) {
        guard let openedAt else { return }
        self.openedAt = nil
        gateway.recordConnection?(.socketClosed(reason: reason, closeCode: code, lastedMs: openedAt.elapsedMs))
    }
}
