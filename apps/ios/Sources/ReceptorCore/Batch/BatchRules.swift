public enum BatchRules {
    public static let maxAsking = 20
    public static let msToRun: Int64 = 5_000

    public static func findTooMany(asking: Int) -> CommandFailure? {
        guard asking > maxAsking else {
            return nil
        }
        return Reasons.fail(
            .unavailable,
            "A batch can ask about at most \(maxAsking) steps; this one has \(asking).",
            hint: "Split it into smaller batches."
        )
    }

    public static func findSameItem(_ changes: [(step: Int, items: Set<ChangedItem>)]) -> CommandFailure? {
        var stepByItem: [ChangedItem: Int] = [:]
        for (step, items) in changes {
            if let item = items.first(where: { stepByItem[$0] != nil }), let earlier = stepByItem[item] {
                return Reasons.fail(
                    .failed,
                    "Steps \(earlier) and \(step) change the same \(item.noun). Nothing in the batch ran.",
                    hint: "Send them separately."
                )
            }
            stepByItem.merge(items.map { ($0, step) }) { first, _ in first }
        }
        return nil
    }
}
