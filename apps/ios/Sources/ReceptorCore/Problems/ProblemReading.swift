public struct ProblemReading: Equatable, Sendable {
    public let current: Set<OwnerProblem>
    public let unknown: Set<ProblemConcern>
    public let endedAtMs: [OwnerProblem: Int64]

    public init(
        current: Set<OwnerProblem>,
        unknown: Set<ProblemConcern> = [],
        endedAtMs: [OwnerProblem: Int64] = [:]
    ) {
        self.current = current
        self.unknown = unknown
        self.endedAtMs = endedAtMs
    }

    func hasEnded(_ problem: OwnerProblem) -> Bool {
        !current.contains(problem) && !unknown.contains(problem.concern)
    }
}
