import ReceptorCore

struct ProblemNotice: Equatable, Sendable {
    static let threadId = "problems"
    private static let idPrefix = "problem."

    let concern: ProblemConcern
    let words: ProblemWords
    let dueAtMs: Int64

    var id: String {
        Self.toId(concern)
    }

    static func toId(_ concern: ProblemConcern) -> String {
        idPrefix + concern.key
    }

    static func list(_ dueAtMs: [ProblemConcern: Int64], facts: ProblemFacts, deviceNoun: String) -> [ProblemNotice] {
        ProblemConcern.allCases.compactMap { concern in
            guard let dueMs = dueAtMs[concern], !facts.endsBefore(dueMs, concern: concern) else {
                return nil
            }
            return ProblemWords.find(concern, facts: facts, deviceNoun: deviceNoun).map {
                ProblemNotice(concern: concern, words: $0, dueAtMs: dueMs)
            }
        }
    }
}

extension ProblemFacts {
    fileprivate func endsBefore(_ dueMs: Int64, concern: ProblemConcern) -> Bool {
        concern == .usageLimit && usagePause?.isActive(nowMs: dueMs) != true
    }
}
