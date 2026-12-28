import Foundation
import HealthKit
import ReceptorCore

enum HealthEntryMetadata {
    static let entryKey = "ReceptorEntry"
    static let title = "ReceptorTitle"
    static let notes = "ReceptorNotes"

    static func build(key: String, part: String? = nil, version: Int64, zone: TimeZone, extra: [String: String?] = [:]) -> [String: Any] {
        let common: [String: Any] = [
            entryKey: key,
            HKMetadataKeyWasUserEntered: true,
            HKMetadataKeyTimeZone: zone.identifier,
            HKMetadataKeySyncIdentifier: part.map { "\(key).\($0)" } ?? key,
            HKMetadataKeySyncVersion: NSNumber(value: version),
        ]
        return common.merging(extra.compactMapValues { $0 as Any? }) { first, _ in first }
    }

    static func findVersion(_ sample: HKSample) -> Int64? {
        (sample.metadata?[HKMetadataKeySyncVersion] as? NSNumber)?.int64Value
    }
}

enum HealthEntryMap {
    static func buildSample(_ stored: HealthStoredEntry, version: Int64, zone: TimeZone) -> HKSample? {
        let entry = stored.entry
        let start = CommandTime.toDate(entry.startMs)
        let end = CommandTime.toDate(entry.endMs)
        switch entry.body {
        case .weight(let kg):
            return buildAmount(.weight, value: kg, key: stored.key, version: version, zone: zone, start: start, end: end)
        case .bodyFat(let percent):
            return buildAmount(.bodyFat, value: percent, key: stored.key, version: version, zone: zone, start: start, end: end)
        case .nutrition(let nutrients, let name):
            let parts = listParts(nutrients).map { part in
                HKQuantitySample(
                    type: HKQuantityType(part.identifier),
                    quantity: HKQuantity(unit: part.unit, doubleValue: part.value),
                    start: start,
                    end: end,
                    metadata: HealthEntryMetadata.build(
                        key: stored.key,
                        part: part.identifier.rawValue,
                        version: version,
                        zone: zone,
                        extra: [HKMetadataKeyFoodType: name]
                    )
                )
            }
            return HKCorrelation(
                type: HKCorrelationType(.food),
                start: start,
                end: end,
                objects: Set(parts),
                metadata: HealthEntryMetadata.build(
                    key: stored.key,
                    version: version,
                    zone: zone,
                    extra: [HKMetadataKeyFoodType: name]
                )
            )
        case .exercise:
            return nil
        }
    }

    static func listNewest(_ samples: [HKSample]) -> [HealthStoredEntry] {
        let newestFirst = samples.sorted { (HealthEntryMetadata.findVersion($0) ?? 0) > (HealthEntryMetadata.findVersion($1) ?? 0) }
        var keys: Set<String> = []
        return newestFirst.compactMap(findStored).filter { keys.insert($0.key).inserted }
    }

    static func findStored(_ sample: HKSample) -> HealthStoredEntry? {
        guard let key = sample.metadata?[HealthEntryMetadata.entryKey] as? String, let body = findBody(sample) else {
            return nil
        }
        let entry = HealthEntry(body: body, startMs: CommandTime.toMs(sample.startDate), endMs: CommandTime.toMs(sample.endDate))
        return HealthStoredEntry(key: key, entry: entry)
    }

    private static func findBody(_ sample: HKSample) -> HealthEntryBody? {
        switch sample {
        case let workout as HKWorkout:
            guard let kind = HealthActivityName.findKind(workout.workoutActivityType) else {
                return nil
            }
            return .exercise(
                kind: kind,
                title: workout.metadata?[HealthEntryMetadata.title] as? String,
                notes: workout.metadata?[HealthEntryMetadata.notes] as? String
            )
        case let meal as HKCorrelation:
            let nutrients = HealthRecordMap.readNutrients(meal.objects.compactMap { $0 as? HKQuantitySample })
            return .nutrition(round(nutrients), name: meal.metadata?[HKMetadataKeyFoodType] as? String)
        case let quantity as HKQuantitySample where quantity.quantityType == HKQuantityType(.bodyMass):
            return readAmount(.weight, quantity).map { .weight(kg: $0) }
        case let quantity as HKQuantitySample where quantity.quantityType == HKQuantityType(.bodyFatPercentage):
            return readAmount(.bodyFat, quantity).map { .bodyFat(percent: $0) }
        default:
            return nil
        }
    }

    private static func buildAmount(
        _ type: HealthType,
        value: Double,
        key: String,
        version: Int64,
        zone: TimeZone,
        start: Date,
        end: Date
    ) -> HKSample? {
        HealthStoreTypes.findAmount(type).map { amount in
            HKQuantitySample(
                type: HKQuantityType(amount.identifier),
                quantity: amount.toQuantity(value),
                start: start,
                end: end,
                metadata: HealthEntryMetadata.build(key: key, version: version, zone: zone)
            )
        }
    }

    static func listParts(_ nutrients: HealthNutrients) -> [(identifier: HKQuantityTypeIdentifier, unit: HKUnit, value: Double)] {
        let all: [(HKQuantityTypeIdentifier, HKUnit, Double?)] = [
            (.dietaryEnergyConsumed, .kilocalorie(), nutrients.kcal),
            (.dietaryProtein, .gram(), nutrients.proteinG),
            (.dietaryCarbohydrates, .gram(), nutrients.carbsG),
            (.dietaryFatTotal, .gram(), nutrients.fatG),
        ]
        return all.compactMap { identifier, unit, value in value.map { (identifier, unit, $0) } }
    }

    private static func readAmount(_ type: HealthType, _ sample: HKQuantitySample) -> Double? {
        HealthStoreTypes.findAmount(type).map { HealthStoredEntry.toStoredAmount($0.toValue(sample.quantity)) }
    }

    private static func round(_ nutrients: HealthNutrients) -> HealthNutrients {
        HealthNutrients(
            kcal: nutrients.kcal.map(HealthStoredEntry.toStoredAmount),
            proteinG: nutrients.proteinG.map(HealthStoredEntry.toStoredAmount),
            carbsG: nutrients.carbsG.map(HealthStoredEntry.toStoredAmount),
            fatG: nutrients.fatG.map(HealthStoredEntry.toStoredAmount)
        )
    }
}
