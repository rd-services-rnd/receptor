import Foundation

public enum ChangeFlow {
    public static func run<Outcome: Sendable>(
        _ change: PreparedChange<Outcome>,
        ask: (ChangePreview) async -> CommandFailure?,
        findRefusal: () -> CommandFailure?
    ) async throws -> Outcome {
        if let failure = await ask(change.preview) {
            throw failure
        }
        if let refusal = findRefusal() {
            throw refusal
        }
        return try await change.commit()
    }
}

public enum ChangeCheck {
    public static func requireSame<Item: Equatable>(_ current: Item, approved: Item, noun: String) throws {
        guard current == approved else {
            throw Reasons.fail(
                .failed,
                "The \(noun) changed while the owner was asked. Nothing was done.",
                hint: "Read it again, then ask again."
            )
        }
    }

    static func buildMissing(_ noun: String, id: String, hint: String) -> CommandFailure {
        Reasons.fail(.notFound, "No \(noun) with id \(id).", hint: hint)
    }

    static func buildNothingToChange(_ noun: String) -> CommandFailure {
        Reasons.fail(.failed, "The \(noun) already has those values. Nothing was done.")
    }

    static func requireWritable(_ folder: CalendarInfo, noun: String) throws {
        guard folder.isWritable else {
            throw Reasons.fail(.unavailable, "That \(noun) can't be changed on this phone.")
        }
    }
}

public enum Edited<Value: Sendable & Equatable>: Sendable, Equatable {
    case kept
    case set(Value)

    public func apply(to current: Value) -> Value {
        switch self {
        case .kept: current
        case .set(let value): value
        }
    }
}
