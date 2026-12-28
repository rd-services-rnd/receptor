import Foundation

public struct HealthField: Sendable, Equatable {
    public let key: String
    public let value: JsonValue
}

public struct HealthRow: Sendable, Equatable {
    public let fields: [HealthField]

    init(_ pairs: KeyValuePairs<String, JsonValue?>) {
        fields = pairs.compactMap { key, value in
            value.map { HealthField(key: key, value: $0) }
        }
    }

    public func find(_ key: String) -> JsonValue? {
        fields.first { $0.key == key }?.value
    }
}

public struct HealthReply: Sendable, Equatable {
    public let rows: [HealthRow]
    public let empty: String
    public let hasMore: Bool
    private let limits: String?

    init(rows: [HealthRow], empty: String, note: String?, hasMore: Bool = false) {
        self.rows = rows
        self.empty = empty
        self.hasMore = hasMore
        limits = note
    }

    public var note: String? {
        buildNote(isCut: false)
    }

    public func buildNote(isCut: Bool) -> String? {
        let more = isCut ? HealthNotes.cut : hasMore ? HealthNotes.more : nil
        let notes = [limits, more].compactMap { $0 }
        return notes.isEmpty ? nil : notes.joined(separator: " ")
    }
}

enum HealthText {
    private static let dailyPlaces = 2

    static func amount(_ value: Double?, unit: String) -> JsonValue? {
        value.map { .string("\(number($0)) \(unit)") }
    }

    static func percent(_ value: Double) -> JsonValue {
        .string("\(number(value))%")
    }

    static func number(_ value: Double) -> String {
        String(round(value, places: 3))
    }

    static func short(_ value: Double) -> String {
        let text = String(value)
        return text.hasSuffix(".0") ? String(text.dropLast(2)) : text
    }

    static func round(_ value: Double, places: Int) -> Double {
        let scale = pow(10.0, Double(places))
        return (value * scale).rounded() / scale
    }

    static func rounded(_ value: Double?) -> JsonValue {
        value.map { .double(round($0, places: dailyPlaces)) } ?? .null
    }

    static func whole(_ value: Double) -> JsonValue {
        .int(Int64(value.rounded()))
    }
}

struct HealthRows: Sendable {
    let time: HealthTimes

    func build(_ record: HealthRecord) -> HealthRow {
        let start = JsonValue.string(time.format(record.startMs))
        let end = JsonValue.string(time.format(record.endMs))
        let source = JsonValue.string(record.source)
        switch record.body {
        case .amount(let type, let value):
            return buildAmount(type, value: value, start: start, end: end, source: source)
        case .bloodPressure(let systolic, let diastolic):
            return HealthRow([
                "time": start,
                "systolic": HealthText.amount(systolic, unit: "mmHg"),
                "diastolic": HealthText.amount(diastolic, unit: "mmHg"),
                "source": source,
            ])
        case .sleep(let stage):
            return HealthRow(["start_time": start, "end_time": end, "stage": .string(stage.rawValue), "source": source])
        case .exercise(let workout):
            return HealthRow([
                "start_time": start,
                "end_time": end,
                "exercise_type": .string(workout.activity),
                "title": workout.title.map(JsonValue.string),
                "notes": workout.notes.map(JsonValue.string),
                "energy": HealthText.amount(workout.energyKcal, unit: "kcal"),
                "distance": HealthText.amount(workout.distanceM, unit: "meters"),
                "source": source,
            ])
        case .nutrition(let nutrients, let name):
            return HealthRow([
                "start_time": start,
                "end_time": end,
                "name": name.map(JsonValue.string),
                "energy": HealthText.amount(nutrients.kcal, unit: "kcal"),
                "protein": HealthText.amount(nutrients.proteinG, unit: "g"),
                "total_carbohydrate": HealthText.amount(nutrients.carbsG, unit: "g"),
                "total_fat": HealthText.amount(nutrients.fatG, unit: "g"),
                "source": source,
            ])
        }
    }

    private func buildAmount(_ type: HealthType, value: Double, start: JsonValue, end: JsonValue, source: JsonValue) -> HealthRow {
        let measure = type.measure.map(JsonValue.string)
        switch type {
        case .steps:
            return HealthRow(["start_time": start, "end_time": end, "count": HealthText.whole(value), "source": source])
        case .floors:
            return HealthRow(["start_time": start, "end_time": end, "floors": .double(value), "source": source])
        case .distance:
            return HealthRow([
                "start_time": start, "end_time": end, "distance": HealthText.amount(value, unit: "meters"),
                "measure": measure, "source": source,
            ])
        case .activeCalories:
            return HealthRow(["start_time": start, "end_time": end, "energy": HealthText.amount(value, unit: "kcal"), "source": source])
        case .hydration:
            return HealthRow(["start_time": start, "end_time": end, "volume": HealthText.amount(value, unit: "L"), "source": source])
        case .heartRate:
            let sample = JsonValue.object(["beats_per_minute": HealthText.whole(value), "time": start])
            return HealthRow(["start_time": start, "end_time": end, "samples": .array([sample]), "source": source])
        case .restingHeartRate:
            return HealthRow(["time": start, "beats_per_minute": HealthText.whole(value), "source": source])
        case .heartRateVariability:
            return HealthRow([
                "time": start, "heart_rate_variability_millis": .double(HealthText.round(value, places: 3)),
                "measure": measure, "source": source,
            ])
        case .vo2Max:
            let shown = JsonValue.double(HealthText.round(value, places: 3))
            return HealthRow(["time": start, "vo2_milliliters_per_minute_kilogram": shown, "source": source])
        case .weight:
            return HealthRow(["time": start, "weight": HealthText.amount(value, unit: "kg"), "source": source])
        case .height:
            return HealthRow(["time": start, "height": HealthText.amount(value, unit: "meters"), "source": source])
        case .bodyFat:
            return HealthRow(["time": start, "percentage": HealthText.percent(value), "source": source])
        case .bloodGlucose:
            return HealthRow(["time": start, "level": HealthText.amount(value, unit: "mmol/L"), "source": source])
        case .oxygenSaturation:
            return HealthRow(["time": start, "percentage": HealthText.percent(value), "source": source])
        case .respiratoryRate:
            return HealthRow(["time": start, "rate": .double(HealthText.round(value, places: 3)), "source": source])
        case .bodyTemperature:
            return HealthRow(["time": start, "temperature": HealthText.amount(value, unit: "Celsius"), "source": source])
        case .speed, .power:
            let unit = type == .speed ? "meters/sec" : "Watts"
            let sample = JsonValue.object([type.key: .string("\(HealthText.number(value)) \(unit)"), "time": start])
            return HealthRow(["start_time": start, "end_time": end, "samples": .array([sample]), "measure": measure, "source": source])
        case .totalCalories, .exercise, .sleep, .nutrition, .bloodPressure:
            return HealthRow(["start_time": start, "end_time": end, "value": .double(value), "source": source])
        }
    }
}
