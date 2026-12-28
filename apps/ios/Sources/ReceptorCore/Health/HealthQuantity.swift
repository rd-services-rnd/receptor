public enum HealthQuantity: Sendable, Equatable, Hashable, CaseIterable {
    case steps
    case distance
    case floors
    case activeEnergy
    case restingEnergy
    case heartRate
    case restingHeartRate
    case weight
    case water
    case heartRateVariability
    case vo2Max
    case bodyFat
    case dietaryEnergy
    case protein
    case carbohydrate
    case fat

    public var unit: String {
        switch self {
        case .steps: "steps"
        case .distance: "m"
        case .floors: "floors"
        case .activeEnergy, .restingEnergy, .dietaryEnergy: "kcal"
        case .heartRate, .restingHeartRate: "bpm"
        case .weight: "kg"
        case .water: "l"
        case .heartRateVariability: "ms"
        case .vo2Max: "ml/kg/min"
        case .bodyFat: "%"
        case .protein, .carbohydrate, .fat: "g"
        }
    }

    public var isTotal: Bool {
        switch self {
        case .steps, .distance, .floors, .activeEnergy, .restingEnergy, .water: true
        case .dietaryEnergy, .protein, .carbohydrate, .fat: true
        case .heartRate, .restingHeartRate, .weight, .heartRateVariability, .vo2Max, .bodyFat: false
        }
    }
}
