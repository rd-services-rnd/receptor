import Foundation

public enum PushWakeReport: Equatable, Sendable {
    case wakeFinished(wakeId: String, outcome: PushWakeOutcome)
    case enrolmentForgotten

    public func dismisses(_ payload: Data) -> Bool {
        guard case .wakeFinished(let wakeId, .served) = self else { return false }
        return PushWakePayloadParser.find(from: payload) == PushWakeSignal(wakeId: wakeId, kind: .alert)
    }
}
