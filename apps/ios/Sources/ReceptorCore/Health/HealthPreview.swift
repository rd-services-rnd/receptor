import Foundation

struct HealthPreview: Sendable {
    struct Item: Sendable, Equatable {
        let before: HealthEntry?
        let after: HealthEntry
    }

    private typealias Fact = (label: String, value: String?)

    let time: ItemTimeText

    func buildWrite(_ items: [Item], type: HealthType) -> ChangePreview {
        let isEdit = items.allSatisfy { $0.before != nil }
        let rows = items.count == 1
            ? items.flatMap(listRows)
            : items.enumerated().map { buildNumberedRow($1, number: $0 + 1) }
        return ChangePreview(kind: isEdit ? .edit : .add, item: Self.buildItem(type, count: items.count), rows: rows, count: items.count)
    }

    func buildDelete(_ entries: [HealthEntry], type: HealthType) -> ChangePreview {
        let rows = entries.count == 1
            ? entries.flatMap { listRows(Item(before: nil, after: $0)) }
            : entries.enumerated().map { buildNumberedRow(Item(before: nil, after: $1), number: $0 + 1) }
        return ChangePreview(kind: .delete, item: Self.buildItem(type, count: entries.count), rows: rows, count: entries.count)
    }

    static func buildItem(_ type: HealthType, count: Int) -> String {
        count == 1 ? type.noun : "\(type.noun), \(count) entries"
    }

    private func listRows(_ item: Item) -> [ChangeRow] {
        let after = listFacts(item.after)
        guard let before = item.before.map(listFacts) else {
            return Self.toRows(after[...])
        }
        return ChangeRow.listEdit(
            name: Self.toRows(after.prefix(1)),
            changes: zip(before, after).compactMap { ChangeRow.find($1.label, before: $0.value, after: $1.value, toShown: { $0 }) },
            details: Self.toRows(after.dropFirst())
        )
    }

    private static func toRows(_ facts: ArraySlice<Fact>) -> [ChangeRow] {
        facts.compactMap { fact in fact.value.map { .fact(label: fact.label, value: $0) } }
    }

    private func buildNumberedRow(_ item: Item, number: Int) -> ChangeRow {
        let label = "\(number). \(item.after.body.type.noun.prefix(1).uppercased())\(item.after.body.type.noun.dropFirst())"
        let after = buildSummary(item.after)
        guard let before = item.before.map(buildSummary), before != after else {
            return .fact(label: label, value: after)
        }
        return .change(label: label, before: before, after: after)
    }

    private func buildSummary(_ entry: HealthEntry) -> String {
        let facts = listFacts(entry).compactMap { fact in fact.value.map { "\(fact.label): \($0)" } }
        return facts.joined(separator: "\n")
    }

    private func listFacts(_ entry: HealthEntry) -> [Fact] {
        switch entry.body {
        case .weight(let kg):
            [(HealthType.weight.label, "\(HealthText.short(kg)) kg"), ("When", buildMoment(entry.startMs))]
        case .bodyFat(let percent):
            [(HealthType.bodyFat.label, "\(HealthText.short(percent))%"), ("When", buildMoment(entry.startMs))]
        case .exercise(let kind, let title, let notes):
            [("Workout", kind.label), ("Title", title.map(RequestText.toVisibleLine))] + listSpan(entry) + [("Notes", notes.map(RequestText.toVisible))]
        case .nutrition(let nutrients, let name):
            [
                ("Food", name.map(RequestText.toVisibleLine)),
                ("Energy", nutrients.kcal.map { "\(HealthText.short($0)) kcal" }),
                ("Protein", nutrients.proteinG.map(toGrams)),
                ("Carbohydrate", nutrients.carbsG.map(toGrams)),
                ("Fat", nutrients.fatG.map(toGrams)),
            ] + listSpan(entry)
        }
    }

    private func listSpan(_ entry: HealthEntry) -> [Fact] {
        [("Start", buildMoment(entry.startMs)), ("End", buildMoment(entry.endMs))]
    }

    private func toGrams(_ value: Double) -> String {
        "\(HealthText.short(value)) g"
    }

    private func buildMoment(_ ms: Int64) -> String {
        time.buildMoment(ms, zoneId: nil)
    }
}
