public struct ProblemRecord: Equatable, Sendable {
    public static let empty = ProblemRecord()

    public let told: Set<OwnerProblem>
    public let dismissed: Set<OwnerProblem>
    public let changingSinceMs: [OwnerProblem: Int64]
    public let scheduledAtMs: [OwnerProblem: Int64]

    public init(
        told: Set<OwnerProblem> = [],
        dismissed: Set<OwnerProblem> = [],
        changingSinceMs: [OwnerProblem: Int64] = [:],
        scheduledAtMs: [OwnerProblem: Int64] = [:]
    ) {
        self.told = told
        self.dismissed = dismissed
        self.changingSinceMs = changingSinceMs
        self.scheduledAtMs = scheduledAtMs.filter { changingSinceMs[$0.key] != nil && !told.contains($0.key) }
    }

    var untoldSinceMs: [OwnerProblem: Int64] {
        changingSinceMs.filter { !told.contains($0.key) }
    }

    func with(scheduledAtMs: [OwnerProblem: Int64]) -> ProblemRecord {
        ProblemRecord(told: told, dismissed: dismissed, changingSinceMs: changingSinceMs, scheduledAtMs: scheduledAtMs)
    }

    private func assumingAllScheduled() -> ProblemRecord {
        let firstSinceMs = Dictionary(untoldSinceMs.map { ($0.key.concern, $0.value) }, uniquingKeysWith: min)
        let atMs = untoldSinceMs.compactMap { problem, sinceMs -> (OwnerProblem, Int64)? in
            guard let firstMs = firstSinceMs[problem.concern], sinceMs < firstMs + ProblemTracker.settleMs else {
                return nil
            }
            return (problem, firstMs + ProblemTracker.settleMs)
        }
        return with(scheduledAtMs: Dictionary(uniqueKeysWithValues: atMs))
    }
}

extension ProblemRecord: Codable {
    private struct Entry: Codable {
        let concern: String
        let subject: String
        let sinceMs: Int64?
        let atMs: Int64?

        init(_ problem: OwnerProblem, sinceMs: Int64? = nil, atMs: Int64? = nil) {
            concern = problem.concern.key
            subject = problem.subject
            self.sinceMs = sinceMs
            self.atMs = atMs
        }

        var problem: OwnerProblem? {
            ProblemConcern(rawValue: concern).map { OwnerProblem($0, subject: subject) }
        }
    }

    private enum CodingKeys: String, CodingKey {
        case told
        case dismissed
        case changing
        case scheduled
    }

    public init(from decoder: any Decoder) throws {
        let fields = try decoder.container(keyedBy: CodingKeys.self)
        let scheduled = try fields.decodeIfPresent([Entry].self, forKey: .scheduled)
        let stored = ProblemRecord(
            told: Set(try fields.decode([Entry].self, forKey: .told).compactMap(\.problem)),
            dismissed: Set(try fields.decode([Entry].self, forKey: .dismissed).compactMap(\.problem)),
            changingSinceMs: Self.mapTimes(try fields.decode([Entry].self, forKey: .changing), \.sinceMs),
            scheduledAtMs: Self.mapTimes(scheduled ?? [], \.atMs)
        )
        self = scheduled == nil ? stored.assumingAllScheduled() : stored
    }

    public func encode(to encoder: any Encoder) throws {
        var fields = encoder.container(keyedBy: CodingKeys.self)
        try fields.encode(Self.sort(told).map { Entry($0) }, forKey: .told)
        try fields.encode(Self.sort(dismissed).map { Entry($0) }, forKey: .dismissed)
        try fields.encode(
            Self.sort(changingSinceMs.keys).map { Entry($0, sinceMs: changingSinceMs[$0]) },
            forKey: .changing
        )
        try fields.encode(
            Self.sort(scheduledAtMs.keys).map { Entry($0, atMs: scheduledAtMs[$0]) },
            forKey: .scheduled
        )
    }

    private static func mapTimes(_ entries: [Entry], _ time: (Entry) -> Int64?) -> [OwnerProblem: Int64] {
        let times = entries.compactMap { entry -> (OwnerProblem, Int64)? in
            guard let problem = entry.problem, let ms = time(entry) else {
                return nil
            }
            return (problem, ms)
        }
        return Dictionary(times, uniquingKeysWith: min)
    }

    private static func sort(_ problems: some Sequence<OwnerProblem>) -> [OwnerProblem] {
        problems.sorted { ($0.concern.key, $0.subject) < ($1.concern.key, $1.subject) }
    }
}
