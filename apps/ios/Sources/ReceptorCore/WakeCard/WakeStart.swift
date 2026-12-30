import Foundation

public struct WakeStart: Equatable, Hashable, Sendable {
    public let signal: PushWakeSignal
    public let sentAtMs: Int64
    public let deadlineMs: Int64

    public static func parse(wakeId: String, sentAtMs: Int64, deadlineMs: Int64) -> WakeStart? {
        guard let wakeId = PushWakePayloadParser.parseWakeId(wakeId), sentAtMs > 0, deadlineMs > sentAtMs else {
            return nil
        }
        let signal = PushWakeSignal(wakeId: wakeId, kind: .activity, deadlineMs: deadlineMs)
        return WakeStart(signal: signal, sentAtMs: sentAtMs, deadlineMs: deadlineMs)
    }

    public func isLate(atMs nowMs: Int64) -> Bool {
        nowMs > deadlineMs
    }
}
