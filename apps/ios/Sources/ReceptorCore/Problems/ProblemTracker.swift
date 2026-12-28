public struct ProblemNoticePlan: Equatable, Sendable {
    public let dueAtMs: [ProblemConcern: Int64]
    public let cancelled: Set<ProblemConcern>
    public let cleared: Set<ProblemConcern>

    public init(
        dueAtMs: [ProblemConcern: Int64] = [:],
        cancelled: Set<ProblemConcern> = [],
        cleared: Set<ProblemConcern> = []
    ) {
        self.dueAtMs = dueAtMs
        self.cancelled = cancelled
        self.cleared = cleared
    }
}

public struct ProblemTracker: Sendable {
    public static let settleMs: Int64 = 120_000
    public static let shortestWaitMs: Int64 = 1_000

    public private(set) var record: ProblemRecord

    public init(record: ProblemRecord) {
        self.record = record
    }

    public mutating func update(_ reading: ProblemReading, canTell: Bool, nowMs: Int64) -> ProblemNoticePlan {
        settle(nowMs: nowMs)
        let before = record
        let ended = before.told.filter(reading.hasEnded)
        let newProblems = canTell ? reading.current.subtracting(before.told) : []
        var changing = before.changingSinceMs.filter { problem, _ in
            reading.unknown.contains(problem.concern) && (canTell || before.told.contains(problem))
        }
        for problem in ended.union(newProblems) {
            let beganAtMs = before.changingSinceMs[problem] ?? reading.endedAtMs[problem] ?? nowMs
            changing[problem] = min(beganAtMs, nowMs)
        }
        record = ProblemRecord(
            told: before.told,
            dismissed: before.dismissed,
            changingSinceMs: changing,
            scheduledAtMs: before.scheduledAtMs.filter { changing[$0.key] == before.changingSinceMs[$0.key] }
        )
        let dueAtMs = findDueTimes(nowMs: nowMs)
        settle(nowMs: nowMs)
        return ProblemNoticePlan(
            dueAtMs: dueAtMs,
            cancelled: Set(before.untoldSinceMs.keys.map(\.concern)).subtracting(dueAtMs.keys),
            cleared: Set(ended.filter { before.changingSinceMs[$0] == nil }.map(\.concern))
        )
    }

    public mutating func markScheduled(_ atMs: [ProblemConcern: Int64], planned: ProblemRecord) {
        let named = planned.untoldSinceMs.filter { record.untoldSinceMs[$0.key] == $0.value }
        let scheduled = named.keys.compactMap { problem in atMs[problem.concern].map { (problem, $0) } }
        record = record.with(scheduledAtMs: record.scheduledAtMs.merging(scheduled) { $1 })
    }

    public mutating func unmarkScheduled(_ concerns: Set<ProblemConcern>) {
        record = record.with(scheduledAtMs: record.scheduledAtMs.filter { !concerns.contains($0.key.concern) })
    }

    public mutating func dismiss(_ problem: OwnerProblem) {
        record = ProblemRecord(
            told: record.told.union([problem]),
            dismissed: record.dismissed.union([problem]),
            changingSinceMs: record.changingSinceMs.filter { $0.key != problem },
            scheduledAtMs: record.scheduledAtMs
        )
    }

    private func findDueTimes(nowMs: Int64) -> [ProblemConcern: Int64] {
        let soonestMs = nowMs + Self.shortestWaitMs
        let times = record.untoldSinceMs.map { problem, sinceMs in
            let settledMs = sinceMs + Self.settleMs
            return (problem.concern, settledMs >= soonestMs ? settledMs : record.scheduledAtMs[problem] ?? soonestMs)
        }
        return Dictionary(times, uniquingKeysWith: min)
    }

    private mutating func settle(nowMs: Int64) {
        let told = record.told
        let scheduledAtMs = record.scheduledAtMs
        let settled = record.changingSinceMs.filter { problem, sinceMs in
            guard !told.contains(problem) else {
                return sinceMs + Self.settleMs <= nowMs
            }
            return scheduledAtMs[problem].map { $0 <= nowMs } ?? false
        }
        let nextTold = told.symmetricDifference(settled.keys)
        record = ProblemRecord(
            told: nextTold,
            dismissed: record.dismissed.intersection(nextTold),
            changingSinceMs: record.changingSinceMs.filter { settled[$0.key] == nil },
            scheduledAtMs: scheduledAtMs
        )
    }
}
