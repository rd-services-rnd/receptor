import HealthKit
import ReceptorCore

enum HealthStoreTypes {
    static let nutrients: [HKQuantityTypeIdentifier] = [
        .dietaryEnergyConsumed, .dietaryProtein, .dietaryCarbohydrates, .dietaryFatTotal,
    ]

    private static var millimolesPerLitre: HKUnit {
        .moleUnit(with: .milli, molarMass: HKUnitMolarMassBloodGlucose).unitDivided(by: .liter())
    }

    static var readable: Set<HKObjectType> {
        HealthType.allCases.reduce(into: Set<HKObjectType>()) { $0.formUnion(listReadable($1)) }
    }

    static var writable: Set<HKSampleType> {
        HealthType.allCases.filter(\.isWritable).reduce(into: Set<HKSampleType>()) { $0.formUnion(listWritable($1)) }
    }

    static func listReadable(_ type: HealthType) -> Set<HKObjectType> {
        switch type {
        case .totalCalories: [HKQuantityType(.activeEnergyBurned), HKQuantityType(.basalEnergyBurned)]
        case .exercise: [HKObjectType.workoutType()]
        case .sleep: [HKCategoryType(.sleepAnalysis)]
        case .nutrition: Set(nutrients.map { HKQuantityType($0) as HKObjectType })
        case .bloodPressure: [HKQuantityType(.bloodPressureSystolic), HKQuantityType(.bloodPressureDiastolic)]
        default: Set((findAmount(type)?.identifiers ?? []).map { HKQuantityType($0) as HKObjectType })
        }
    }

    static func listQueried(_ type: HealthType) -> [HKSampleType] {
        type == .bloodPressure ? [HKCorrelationType(.bloodPressure)] : listReadable(type).compactMap { $0 as? HKSampleType }
    }

    static func listWritable(_ type: HealthType) -> Set<HKSampleType> {
        switch type {
        case .weight: [HKQuantityType(.bodyMass)]
        case .bodyFat: [HKQuantityType(.bodyFatPercentage)]
        case .exercise: [HKObjectType.workoutType()]
        case .nutrition: Set(nutrients.map { HKQuantityType($0) as HKSampleType })
        default: []
        }
    }

    static func findAmount(_ type: HealthType) -> HealthAmount? {
        switch type {
        case .steps: getAmount(.steps)
        case .distance: getAmount(.distance)
        case .floors: getAmount(.floors)
        case .activeCalories: getAmount(.activeEnergy)
        case .heartRate: getAmount(.heartRate)
        case .restingHeartRate: getAmount(.restingHeartRate)
        case .weight: getAmount(.weight)
        case .hydration: getAmount(.water)
        case .heartRateVariability: getAmount(.heartRateVariability)
        case .vo2Max: getAmount(.vo2Max)
        case .height: HealthAmount(identifier: .height, unit: .meter())
        case .bodyFat: getAmount(.bodyFat)
        case .bloodGlucose: HealthAmount(identifier: .bloodGlucose, unit: millimolesPerLitre)
        case .oxygenSaturation: HealthAmount(identifier: .oxygenSaturation, unit: .percent(), scale: 100)
        case .respiratoryRate: HealthAmount(identifier: .respiratoryRate, unit: HKUnit(from: "count/min"))
        case .bodyTemperature: HealthAmount(identifier: .bodyTemperature, unit: .degreeCelsius())
        case .speed: HealthAmount(identifier: .walkingSpeed, others: [.runningSpeed, .cyclingSpeed], unit: HKUnit(from: "m/s"))
        case .power: HealthAmount(identifier: .runningPower, others: [.cyclingPower], unit: .watt())
        case .totalCalories, .exercise, .sleep, .nutrition, .bloodPressure: nil
        }
    }

    static func getAmount(_ quantity: HealthQuantity) -> HealthAmount {
        switch quantity {
        case .steps: HealthAmount(identifier: .stepCount, unit: .count())
        case .distance: HealthAmount(identifier: .distanceWalkingRunning, unit: .meter())
        case .floors: HealthAmount(identifier: .flightsClimbed, unit: .count())
        case .activeEnergy: HealthAmount(identifier: .activeEnergyBurned, unit: .kilocalorie())
        case .restingEnergy: HealthAmount(identifier: .basalEnergyBurned, unit: .kilocalorie())
        case .heartRate: HealthAmount(identifier: .heartRate, unit: HKUnit(from: "count/min"))
        case .restingHeartRate: HealthAmount(identifier: .restingHeartRate, unit: HKUnit(from: "count/min"))
        case .weight: HealthAmount(identifier: .bodyMass, unit: .gramUnit(with: .kilo))
        case .water: HealthAmount(identifier: .dietaryWater, unit: .liter())
        case .heartRateVariability: HealthAmount(identifier: .heartRateVariabilitySDNN, unit: .secondUnit(with: .milli))
        case .vo2Max: HealthAmount(identifier: .vo2Max, unit: HKUnit(from: "ml/kg*min"))
        case .bodyFat: HealthAmount(identifier: .bodyFatPercentage, unit: .percent(), scale: 100)
        case .dietaryEnergy: HealthAmount(identifier: .dietaryEnergyConsumed, unit: .kilocalorie())
        case .protein: HealthAmount(identifier: .dietaryProtein, unit: .gram())
        case .carbohydrate: HealthAmount(identifier: .dietaryCarbohydrates, unit: .gram())
        case .fat: HealthAmount(identifier: .dietaryFatTotal, unit: .gram())
        }
    }
}

struct HealthAmount {
    let identifier: HKQuantityTypeIdentifier
    var others: [HKQuantityTypeIdentifier] = []
    let unit: HKUnit
    var scale: Double = 1

    var identifiers: [HKQuantityTypeIdentifier] {
        [identifier] + others
    }

    func toValue(_ quantity: HKQuantity) -> Double {
        quantity.doubleValue(for: unit) * scale
    }

    func toQuantity(_ value: Double) -> HKQuantity {
        HKQuantity(unit: unit, doubleValue: value / scale)
    }
}
