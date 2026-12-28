enum HealthDailyMeasure: Sendable, Equatable {
    case sum(HealthQuantity)
    case average(HealthQuantity)
    case spread(HealthQuantity)
    case energyTotal
    case sleep
    case workouts
    case nutrition

    private static let hoursUnit = "h"
    private static let minutesUnit = "min"

    var unit: String {
        switch self {
        case .sum(let quantity), .average(let quantity), .spread(let quantity): quantity.unit
        case .energyTotal: HealthQuantity.activeEnergy.unit
        case .sleep: Self.hoursUnit
        case .workouts: Self.minutesUnit
        case .nutrition: HealthQuantity.dietaryEnergy.unit
        }
    }
}

extension HealthType {
    var daily: HealthDailyMeasure? {
        switch self {
        case .steps: .sum(.steps)
        case .distance: .sum(.distance)
        case .floors: .sum(.floors)
        case .activeCalories: .sum(.activeEnergy)
        case .totalCalories: .energyTotal
        case .sleep: .sleep
        case .heartRate: .spread(.heartRate)
        case .restingHeartRate: .average(.restingHeartRate)
        case .weight: .average(.weight)
        case .hydration: .sum(.water)
        case .exercise: .workouts
        case .heartRateVariability: .average(.heartRateVariability)
        case .vo2Max: .average(.vo2Max)
        case .bodyFat: .average(.bodyFat)
        case .nutrition: .nutrition
        case .height, .bloodPressure, .bloodGlucose, .oxygenSaturation, .respiratoryRate, .bodyTemperature, .speed, .power: nil
        }
    }

    var dailyUnit: String? {
        daily?.unit
    }

    var dailyMeasure: String? {
        switch self {
        case .sleep: nil
        case .exercise: "workout time from start to end"
        default: measure
        }
    }

    static var dailyKeys: String {
        listKeys { $0.daily != nil }
    }

    static func parseDaily(_ name: String) throws -> (type: HealthType, measure: HealthDailyMeasure) {
        guard let type = HealthType(rawValue: name), let measure = type.daily else {
            throw UsageError("no daily totals for '\(name)'; use \(dailyKeys)")
        }
        return (type, measure)
    }
}
