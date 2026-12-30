import ActivityKit
import ReceptorCore

struct WakeAttributes: ActivityAttributes {
    typealias ContentState = WakeCardState

    let wakeId: String
    let sentAtMs: Int64
    let deadlineMs: Int64
}
