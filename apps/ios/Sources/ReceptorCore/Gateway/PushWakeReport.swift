import Foundation

public enum PushWakeReport: Equatable, Sendable {
    case wakeServed(wakeId: String)
    case wakeFinished(wakeId: String, outcome: PushWakeOutcome)
    case enrolmentForgotten

    public func dismisses(_ payload: Data) -> Bool {
        switch self {
        case .wakeServed(let wakeId), .wakeFinished(let wakeId, .served):
            PushWakePayloadParser.find(from: payload) == PushWakeSignal(wakeId: wakeId, kind: .alert)
        case .wakeFinished, .enrolmentForgotten:
            false
        }
    }
}
