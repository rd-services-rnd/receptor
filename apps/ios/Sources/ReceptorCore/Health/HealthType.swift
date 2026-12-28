import Foundation

public enum HealthType: String, CaseIterable, Sendable, Equatable, Hashable {
    case steps = "steps"
    case distance = "distance"
    case floors = "floors"
    case activeCalories = "active_calories"
    case totalCalories = "total_calories"
    case exercise = "exercise"
    case sleep = "sleep"
    case heartRate = "heart_rate"
    case restingHeartRate = "resting_heart_rate"
    case heartRateVariability = "heart_rate_variability"
    case vo2Max = "vo2_max"
    case bloodPressure = "blood_pressure"
    case bloodGlucose = "blood_glucose"
    case oxygenSaturation = "oxygen_saturation"
    case respiratoryRate = "respiratory_rate"
    case bodyTemperature = "body_temperature"
    case speed = "speed"
    case power = "power"
    case weight = "weight"
    case height = "height"
    case bodyFat = "body_fat"
    case nutrition = "nutrition"
    case hydration = "hydration"

    public var key: String {
        rawValue
    }

    public var label: String {
        switch self {
        case .activeCalories: "Active energy"
        case .totalCalories: "Total energy"
        case .exercise: "Workouts"
        case .nutrition: "Nutrition"
        case .vo2Max: "VO2 max"
        case .hydration: "Water"
        default: noun.prefix(1).uppercased() + noun.dropFirst()
        }
    }

    public var noun: String {
        switch self {
        case .bodyFat: "body fat"
        case .exercise: "workout"
        case .nutrition: "food"
        case .oxygenSaturation: "blood oxygen"
        case .respiratoryRate: "breathing rate"
        default: key.replacingOccurrences(of: "_", with: " ")
        }
    }

    public var measure: String? {
        switch self {
        case .heartRateVariability: "SDNN"
        case .distance: "walking and running"
        case .totalCalories: "active and resting energy"
        case .sleep: "sleep stages"
        case .speed: "walking, running and cycling speed"
        case .power: "running and cycling power"
        default: nil
        }
    }

    public var isWritable: Bool {
        switch self {
        case .weight, .bodyFat, .exercise, .nutrition: true
        default: false
        }
    }

    public var hasRecords: Bool {
        self != .totalCalories
    }

    public static func parse(_ name: String) throws -> HealthType {
        guard let type = HealthType(rawValue: name) else {
            throw UsageError("unknown type '\(name)'; see 'receptor health types'")
        }
        return type
    }

    static func parseWritable(_ name: String) throws -> HealthType {
        guard let type = HealthType(rawValue: name), type.isWritable else {
            throw UsageError("can't write '\(name)'; writable types: \(listKeys { $0.isWritable })")
        }
        return type
    }

    static func listKeys(_ isWanted: (HealthType) -> Bool) -> String {
        allCases.filter(isWanted).map(\.key).joined(separator: ", ")
    }
}
