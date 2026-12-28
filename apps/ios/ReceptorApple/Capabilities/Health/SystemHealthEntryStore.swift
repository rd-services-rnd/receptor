import Foundation
import HealthKit
import ReceptorCore

struct SystemHealthEntryStore: HealthEntryStoring {
    let store: HKHealthStore

    init(store: HKHealthStore = HKHealthStore()) {
        self.store = store
    }

    func canSave(_ entry: HealthEntry) -> Bool {
        listNeededTypes(entry.body).allSatisfy { store.authorizationStatus(for: $0) == .sharingAuthorized }
    }

    func listOwnEntries(_ type: HealthType, keys: Set<String>) async throws -> [HealthStoredEntry] {
        guard !keys.isEmpty else {
            return []
        }
        return try await listEntries(type, matching: Self.matchKeys(keys))
    }

    func listOwnEntries(_ type: HealthType, range: HealthRange) async throws -> [HealthStoredEntry] {
        try await listEntries(type, matching: HKQuery.predicateForSamples(
            withStart: CommandTime.toDate(range.startMs),
            end: CommandTime.toDate(range.endMs),
            options: .strictStartDate
        ))
    }

    func save(_ entries: [HealthStoredEntry], version: Int64) async throws -> HealthSaveState {
        let zone = TimeZone.autoupdatingCurrent
        return try await HealthStoreFailure.mapping {
            let samples = entries.compactMap { HealthEntryMap.buildSample($0, version: version, zone: zone) }
            if !samples.isEmpty {
                try await store.save(samples)
            }
            return try await saveWorkouts(entries, version: version, zone: zone)
        }
    }

    func removeOlder(_ type: HealthType, keys: Set<String>, version: Int64) async -> Bool {
        do {
            let samples = try await listOwnSamples(type, matching: Self.matchKeys(keys), includesParts: true)
            let older = samples.filter { HealthEntryMetadata.findVersion($0).map { $0 < version } ?? false }
            if !older.isEmpty {
                try await store.delete(older)
            }
            return true
        } catch {
            AppLog.record(.healthOlderNotRemoved)
            return false
        }
    }

    func delete(_ type: HealthType, keys: Set<String>) async throws {
        try await HealthStoreFailure.mapping {
            let samples = try await listOwnSamples(type, matching: Self.matchKeys(keys), includesParts: true)
            guard !samples.isEmpty else {
                return
            }
            try await store.delete(samples)
        }
    }

    private func saveWorkouts(_ entries: [HealthStoredEntry], version: Int64, zone: TimeZone) async throws -> HealthSaveState {
        var state = HealthSaveState.saved
        for (index, entry) in entries.enumerated() {
            guard case .exercise(let kind, let title, let notes) = entry.entry.body else {
                continue
            }
            let metadata = HealthEntryMetadata.build(
                key: entry.key,
                version: version,
                zone: zone,
                extra: [HealthEntryMetadata.title: title, HealthEntryMetadata.notes: notes]
            )
            do {
                if try await saveWorkout(entry.entry, kind: kind, metadata: metadata) == .savedUntilUnlock {
                    state = .savedUntilUnlock
                }
            } catch where index > 0 {
                AppLog.record(.healthBatchCutShort)
                throw Reasons.fail(.failed, "\(index) of \(entries.count) added, then Apple Health stopped. The rest weren't added.")
            }
        }
        return state
    }

    private func saveWorkout(
        _ entry: HealthEntry,
        kind: HealthExerciseKind,
        metadata: [String: Any]
    ) async throws -> HealthSaveState {
        let configuration = HKWorkoutConfiguration()
        configuration.activityType = HealthActivityName.toActivity(kind)
        let builder = HKWorkoutBuilder(healthStore: store, configuration: configuration, device: nil)
        try await builder.beginCollection(at: CommandTime.toDate(entry.startMs))
        try await builder.addMetadata(metadata)
        try await builder.endCollection(at: CommandTime.toDate(entry.endMs))
        return Self.toSaveState(try await builder.finishWorkout())
    }

    static func toSaveState(_ workout: HKWorkout?) -> HealthSaveState {
        workout == nil ? .savedUntilUnlock : .saved
    }

    private func listEntries(_ type: HealthType, matching predicate: NSPredicate) async throws -> [HealthStoredEntry] {
        try await HealthStoreFailure.mapping {
            let samples = try await listOwnSamples(type, matching: predicate, includesParts: false)
            return HealthEntryMap.listNewest(samples)
        }
    }

    private func listOwnSamples(_ type: HealthType, matching predicate: NSPredicate, includesParts: Bool) async throws -> [HKSample] {
        let own = NSCompoundPredicate(andPredicateWithSubpredicates: [predicate, HKQuery.predicateForObjects(from: HKSource.default())])
        let parts = type == .nutrition ? Set<HKSampleType>([HKCorrelationType(.food)]) : HealthStoreTypes.listWritable(type)
        let types = type == .nutrition && includesParts ? parts.union(HealthStoreTypes.listWritable(type)) : parts
        let descriptor = HKSampleQueryDescriptor(
            predicates: types.map { .sample(type: $0, predicate: own) },
            sortDescriptors: [SortDescriptor(\.startDate)]
        )
        return try await descriptor.result(for: store)
    }

    private func listNeededTypes(_ body: HealthEntryBody) -> [HKObjectType] {
        guard case .nutrition(let nutrients, _) = body else {
            return Array(HealthStoreTypes.listWritable(body.type))
        }
        return HealthEntryMap.listParts(nutrients).map { HKQuantityType($0.identifier) }
    }

    private static func matchKeys(_ keys: Set<String>) -> NSPredicate {
        HKQuery.predicateForObjects(withMetadataKey: HealthEntryMetadata.entryKey, allowedValues: Array(keys))
    }
}
