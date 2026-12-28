import HealthKit
import ReceptorCore

enum HealthRecordMap {
    static func find(_ sample: HKSample, type: HealthType) -> HealthRecord? {
        findBody(sample, type: type).map {
            HealthRecord(
                startMs: CommandTime.toMs(sample.startDate),
                endMs: CommandTime.toMs(sample.endDate),
                source: sample.sourceRevision.source.bundleIdentifier,
                body: $0
            )
        }
    }

    static func readNutrients(_ samples: [HKQuantitySample]) -> HealthNutrients {
        func find(_ identifier: HKQuantityTypeIdentifier, unit: HKUnit) -> Double? {
            samples.first { $0.quantityType == HKQuantityType(identifier) }?.quantity.doubleValue(for: unit)
        }
        return HealthNutrients(
            kcal: find(.dietaryEnergyConsumed, unit: .kilocalorie()),
            proteinG: find(.dietaryProtein, unit: .gram()),
            carbsG: find(.dietaryCarbohydrates, unit: .gram()),
            fatG: find(.dietaryFatTotal, unit: .gram())
        )
    }

    private static func findBody(_ sample: HKSample, type: HealthType) -> HealthRecordBody? {
        switch sample {
        case let workout as HKWorkout:
            return .exercise(buildWorkout(workout))
        case let sleep as HKCategorySample where type == .sleep:
            return .sleep(toStage(sleep.value))
        case let pressure as HKCorrelation where type == .bloodPressure:
            return findPressure(pressure)
        case let meal as HKCorrelation:
            let nutrients = readNutrients(meal.objects.compactMap { $0 as? HKQuantitySample })
            return nutrients.isEmpty ? nil : .nutrition(nutrients, name: meal.metadata?[HKMetadataKeyFoodType] as? String)
        case let quantity as HKQuantitySample where type == .nutrition:
            return .nutrition(readNutrients([quantity]), name: quantity.metadata?[HKMetadataKeyFoodType] as? String)
        case let quantity as HKQuantitySample:
            return HealthStoreTypes.findAmount(type).map { .amount(type, $0.toValue(quantity.quantity)) }
        default:
            return nil
        }
    }

    private static func findPressure(_ reading: HKCorrelation) -> HealthRecordBody? {
        func find(_ identifier: HKQuantityTypeIdentifier) -> Double? {
            let samples = reading.objects(for: HKQuantityType(identifier)).compactMap { $0 as? HKQuantitySample }
            return samples.first?.quantity.doubleValue(for: .millimeterOfMercury())
        }
        guard let systolic = find(.bloodPressureSystolic), let diastolic = find(.bloodPressureDiastolic) else {
            return nil
        }
        return .bloodPressure(systolicMmHg: systolic, diastolicMmHg: diastolic)
    }

    private static func buildWorkout(_ workout: HKWorkout) -> HealthWorkout {
        let energy = workout.statistics(for: HKQuantityType(.activeEnergyBurned))?.sumQuantity()
        let distance = workout.statistics(for: HKQuantityType(.distanceWalkingRunning))?.sumQuantity()
        let brand = workout.metadata?[HKMetadataKeyWorkoutBrandName] as? String
        return HealthWorkout(
            activity: HealthActivityName.build(workout.workoutActivityType),
            title: workout.metadata?[HealthEntryMetadata.title] as? String ?? brand,
            notes: workout.metadata?[HealthEntryMetadata.notes] as? String,
            energyKcal: energy?.doubleValue(for: .kilocalorie()),
            distanceM: distance?.doubleValue(for: .meter())
        )
    }

    private static func toStage(_ value: Int) -> HealthSleepStage {
        switch HKCategoryValueSleepAnalysis(rawValue: value) {
        case .inBed: .inBed
        case .awake: .awake
        case .asleepUnspecified: .asleep
        case .asleepCore: .core
        case .asleepDeep: .deep
        case .asleepREM: .rem
        default: .unknown
        }
    }
}
