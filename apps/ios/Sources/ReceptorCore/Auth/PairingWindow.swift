import Foundation

public final class PairingWindow: @unchecked Sendable {
    public static let graceMs: Int64 = 5 * 60_000

    private enum State {
        case closed
        case held(holders: Int)
        case openUntil(atMs: Int64)
    }

    private let clock: any Clock
    private let lock = NSLock()
    private var state: State = .closed

    public init(clock: any Clock) {
        self.clock = clock
    }

    public func hold() {
        lock.withLock {
            switch state {
            case .held(let holders):
                state = .held(holders: holders + 1)
            case .closed, .openUntil:
                state = .held(holders: 1)
            }
        }
    }

    public func release() {
        lock.withLock {
            guard case .held(let holders) = state else {
                return
            }
            if holders > 1 {
                state = .held(holders: holders - 1)
            } else {
                state = .openUntil(atMs: clock.nowMs() + Self.graceMs)
            }
        }
    }

    public func isOpen() -> Bool {
        lock.withLock {
            switch state {
            case .closed:
                return false
            case .held:
                return true
            case .openUntil(let atMs):
                return clock.nowMs() < atMs
            }
        }
    }
}

public enum UnfinishedRegistrations {
    public static let ttlMs: Int64 = 60 * 60_000
    public static let maxKept = 20

    public static func listToDelete(
        clients: [OAuthClient],
        inUseClientIds: Set<String>,
        nowMs: Int64
    ) -> [OAuthClient] {
        let unfinished = clients
            .filter { $0.registration == .unfinished && !inUseClientIds.contains($0.clientId) }
            .sorted { $0.createdAt < $1.createdAt }
        let expired = unfinished.filter { nowMs - $0.createdAt >= ttlMs }
        let live = unfinished.filter { nowMs - $0.createdAt < ttlMs }
        let overflowCount = max(0, live.count - maxKept + 1)
        return expired + Array(live.prefix(overflowCount))
    }
}

public struct MatchNumber: Codable, Sendable, Equatable, Hashable {
    public static let choiceCount = 3
    private static let smallest = 10
    private static let span = 90

    public let answer: String
    public let choices: [String]

    private init(validatedAnswer: String, validatedChoices: [String]) {
        self.answer = validatedAnswer
        self.choices = validatedChoices
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        let answer = try container.decode(String.self, forKey: .answer)
        let choices = try container.decode([String].self, forKey: .choices)
        guard Self.isValid(answer: answer, choices: choices) else {
            throw DecodingError.dataCorruptedError(
                forKey: .choices,
                in: container,
                debugDescription: "Invalid match number choices"
            )
        }
        self.answer = answer
        self.choices = choices
    }

    public func isAnswer(_ picked: String) -> Bool {
        picked == answer
    }

    public static func isShowable(_ number: String) -> Bool {
        let bytes = Array(number.utf8)
        guard bytes.count == 2 else {
            return false
        }
        return (0x31...0x39).contains(bytes[0]) && (0x30...0x39).contains(bytes[1])
    }

    public static func build(ids: Ids) -> MatchNumber {
        var picked: [Int] = []
        while picked.count < choiceCount {
            let candidate = smallest + ids.below(span)
            if !picked.contains(candidate) {
                picked.append(candidate)
            }
        }
        let answer = picked[0]
        var shuffled = picked
        for index in stride(from: shuffled.count - 1, through: 0, by: -1) {
            let swapIndex = ids.below(index + 1)
            shuffled.swapAt(index, swapIndex)
        }
        return MatchNumber(
            validatedAnswer: String(answer),
            validatedChoices: shuffled.map(String.init)
        )
    }

    private static func isValid(answer: String, choices: [String]) -> Bool {
        choices.contains(answer)
            && Set(choices).count == choiceCount
            && choices.allSatisfy(isShowable)
    }
}
