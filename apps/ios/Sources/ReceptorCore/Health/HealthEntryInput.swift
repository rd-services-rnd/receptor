import Foundation

struct HealthEntryInput: Sendable {
    static let idOption = "id"
    static let idLimit = 200
    static let maxHours: Int64 = 24
    static let defaultExerciseMinutes: Int64 = 60
    static let defaultNutritionMinutes: Int64 = 1
    private static let exerciseOptions = ["time", "end", "minutes", "kind", "title", "notes"]
    private static let nutritionOptions = ["time", "end", "minutes", "title", "kcal", "protein", "carbs", "fat"]
    static let optionNames = ["time", "end", "minutes", "kg", "percent", "kind", "title", "notes", "kcal", "protein", "carbs", "fat"]

    let type: HealthType
    let fields: [String: String]
    let time: HealthTimes

    func parse() throws -> HealthDraft {
        let id = try parseId()
        try requireOwnOptions()
        let startMs = try fields["time"].map { try time.parseMinute($0, option: "time") } ?? HealthTimes.toWholeMinute(time.nowMs)
        guard startMs <= time.nowMs else {
            throw UsageError("time is in the future; Apple Health entries must have happened already")
        }
        let body = try parseBody()
        return HealthDraft(id: id, entry: HealthEntry(body: body, startMs: startMs, endMs: try parseEnd(startMs: startMs)))
    }

    private static func listOptions(_ type: HealthType) -> [String] {
        switch type {
        case .weight: ["time", "kg"]
        case .bodyFat: ["time", "percent"]
        case .exercise: exerciseOptions
        case .nutrition: nutritionOptions
        default: []
        }
    }

    private func parseId() throws -> String {
        guard let id = fields[Self.idOption]?.trimmingCharacters(in: .whitespacesAndNewlines), !id.isEmpty else {
            throw UsageError("an id is required, so that sending the same record twice updates it instead of adding a copy")
        }
        guard id.count <= Self.idLimit else {
            throw UsageError("the id can hold at most \(Self.idLimit) characters")
        }
        return id
    }

    private func requireOwnOptions() throws {
        let known = Set(Self.listOptions(type) + [Self.idOption])
        guard let other = fields.keys.filter({ !known.contains($0) }).min() else {
            return
        }
        throw UsageError("the record type \(type.key) doesn't take \(other); it takes \(Self.listOptions(type).joined(separator: ", "))")
    }

    private func parseBody() throws -> HealthEntryBody {
        switch type {
        case .weight:
            guard let kg = try parseNumber("kg", range: 20...400) else {
                throw UsageError("weight needs kg")
            }
            return .weight(kg: kg)
        case .bodyFat:
            guard let percent = try parseNumber("percent", range: 1...80) else {
                throw UsageError("body_fat needs percent")
            }
            return .bodyFat(percent: percent)
        case .exercise:
            return .exercise(kind: try parseKind(), title: try parseTitle(), notes: try parseNotes())
        case .nutrition:
            let nutrients = HealthNutrients(
                kcal: try parseNumber("kcal", range: 0...20_000),
                proteinG: try parseNumber("protein", range: 0...2000),
                carbsG: try parseNumber("carbs", range: 0...2000),
                fatG: try parseNumber("fat", range: 0...2000)
            )
            guard !nutrients.isEmpty else {
                throw UsageError("nutrition needs at least one of kcal, protein, carbs, fat")
            }
            return .nutrition(nutrients, name: try parseTitle())
        default:
            throw UsageError("can't write '\(type.key)'")
        }
    }

    private func parseEnd(startMs: Int64) throws -> Int64 {
        guard type == .exercise || type == .nutrition else {
            return startMs
        }
        let endMs: Int64
        if let end = fields["end"] {
            endMs = try time.parseMinute(end, option: "end")
        } else if let minutes = fields["minutes"] {
            guard let count = Int64(minutes), count > 0 else {
                throw UsageError("minutes needs a whole number from 1, got '\(minutes)'")
            }
            guard count <= Self.maxHours * 60 else {
                throw Self.buildTooLong()
            }
            endMs = startMs + count * HealthTimes.msPerMinute
        } else if type == .exercise {
            endMs = startMs + Self.defaultExerciseMinutes * HealthTimes.msPerMinute
        } else {
            return min(startMs + Self.defaultNutritionMinutes * HealthTimes.msPerMinute, max(startMs, HealthTimes.toWholeMinute(time.nowMs)))
        }
        guard endMs > startMs else {
            throw UsageError("the end must be after the start")
        }
        guard endMs - startMs <= Self.maxHours * 60 * HealthTimes.msPerMinute else {
            throw Self.buildTooLong()
        }
        guard endMs <= time.nowMs else {
            throw UsageError("the end is in the future; give the time it started and its minutes or end")
        }
        return endMs
    }

    private static func buildTooLong() -> UsageError {
        UsageError("an entry can last at most \(maxHours) hours")
    }

    private func parseKind() throws -> HealthExerciseKind {
        let name = fields["kind"] ?? HealthExerciseKind.strength.rawValue
        guard let kind = HealthExerciseKind(rawValue: name) else {
            throw UsageError("unknown kind '\(name)'; use \(HealthExerciseKind.allCases.map(\.rawValue).joined(separator: ", "))")
        }
        return kind
    }

    private func parseTitle() throws -> String? {
        let title = try fields["title"].map { try ChangeText.parseLine($0, option: "title") }
        return title?.isEmpty == false ? title : nil
    }

    private func parseNotes() throws -> String? {
        let notes = try fields["notes"].map { try ChangeText.parseNotes($0, option: "notes") }
        return notes?.isEmpty == false ? notes : nil
    }

    private func parseNumber(_ name: String, range: ClosedRange<Double>) throws -> Double? {
        guard let text = fields[name] else {
            return nil
        }
        guard text.wholeMatch(of: /[0-9]+(\.[0-9]{1,3})?/) != nil, let value = Double(text), value.isFinite else {
            throw UsageError("\(name) needs a number with at most 3 decimal places, got '\(text)'")
        }
        guard range.contains(value) else {
            throw UsageError("\(name) must be between \(HealthText.short(range.lowerBound)) and \(HealthText.short(range.upperBound)), got \(text)")
        }
        return value
    }
}
