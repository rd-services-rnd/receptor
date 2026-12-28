import Foundation
import HealthKit
import ReceptorCore

struct SystemHealthReading: HealthReading {
    let store: HKHealthStore
    let permission: any HealthPermitting

    init(store: HKHealthStore = HKHealthStore()) {
        self.store = store
        permission = SystemHealthPermission(store: store)
    }

    func findAccess() async -> HealthAccess {
        await permission.findAccess()
    }

    func askAccess() async -> HealthAccess {
        await permission.askAccess()
    }

    func listRecords(_ type: HealthType, range: HealthRange, limit: Int?) async throws -> [HealthRecord] {
        let inRange = HKQuery.predicateForSamples(withStart: CommandTime.toDate(range.startMs), end: CommandTime.toDate(range.endMs))
        return try await HealthStoreFailure.mapping {
            guard type == .nutrition else {
                let samples = try await listSamples(type, matching: inRange, limit: limit)
                return samples.compactMap { HealthRecordMap.find($0, type: type) }
            }
            return try await listFood(matching: inRange, limit: limit)
        }
    }

    func listDayTotals(_ quantity: HealthQuantity, range: HealthRange, zone: TimeZone) async throws -> [HealthDayTotal] {
        let amount = HealthStoreTypes.getAmount(quantity)
        let start = CommandTime.toDate(range.startMs)
        let end = CommandTime.toDate(range.endMs)
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = zone
        let predicate = HKSamplePredicate.quantitySample(
            type: HKQuantityType(amount.identifier),
            predicate: HKQuery.predicateForSamples(withStart: start, end: end)
        )
        let options: HKStatisticsOptions = quantity.isTotal ? .cumulativeSum : [.discreteAverage, .discreteMin, .discreteMax]
        let descriptor = HKStatisticsCollectionQueryDescriptor(
            predicate: predicate,
            options: options.union(.separateBySource),
            anchorDate: start,
            intervalComponents: DateComponents(calendar: calendar, timeZone: zone, day: 1)
        )
        return try await HealthStoreFailure.mapping {
            let collection = try await descriptor.result(for: store)
            return collection.statistics()
                .filter { $0.startDate >= start && $0.startDate < end }
                .map { Self.buildTotal($0, amount: amount) }
        }
    }

    func listEarliestShared() async throws -> [HealthType: Int64] {
        guard #available(iOS 27.0, *) else {
            return [:]
        }
        let dates: [HKObjectType: Date]
        do {
            dates = try await store.earliestAuthorizedSampleDate(for: HealthStoreTypes.readable)
        } catch {
            AppLog.record(.healthEarliestUnknown)
            return [:]
        }
        return HealthType.allCases.reduce(into: [:]) { earliest, type in
            let latest = HealthStoreTypes.listReadable(type).compactMap { dates[$0] }.max()
            earliest[type] = latest.map(CommandTime.toMs)
        }
    }

    private func listSamples(_ type: HealthType, matching predicate: NSPredicate, limit: Int?) async throws -> [HKSample] {
        let descriptor = HKSampleQueryDescriptor(
            predicates: HealthStoreTypes.listQueried(type).map { .sample(type: $0, predicate: predicate) },
            sortDescriptors: [SortDescriptor(\.startDate)],
            limit: limit
        )
        return try await descriptor.result(for: store)
    }

    private func listFood(matching predicate: NSPredicate, limit: Int?) async throws -> [HealthRecord] {
        let meals = HKSampleQueryDescriptor(
            predicates: [.sample(type: HKCorrelationType(.food), predicate: predicate)],
            sortDescriptors: [SortDescriptor(\.startDate)],
            limit: limit
        )
        let alone = NSCompoundPredicate(andPredicateWithSubpredicates: [predicate, HKQuery.predicateForObjectsWithNoCorrelation()])
        let samples = try await meals.result(for: store) + listSamples(.nutrition, matching: alone, limit: limit)
        let records = samples.compactMap { HealthRecordMap.find($0, type: .nutrition) }.sorted { $0.startMs < $1.startMs }
        return Array(records.prefix(limit ?? records.count))
    }

    private static func buildTotal(_ statistics: HKStatistics, amount: HealthAmount) -> HealthDayTotal {
        HealthDayTotal(
            dayStartMs: CommandTime.toMs(statistics.startDate),
            sum: statistics.sumQuantity().map(amount.toValue),
            average: statistics.averageQuantity().map(amount.toValue),
            minimum: statistics.minimumQuantity().map(amount.toValue),
            maximum: statistics.maximumQuantity().map(amount.toValue),
            sources: listContributing(statistics)
        )
    }

    private static func listContributing(_ statistics: HKStatistics) -> [String] {
        let contributing = (statistics.sources ?? []).filter {
            statistics.sumQuantity(for: $0) != nil || statistics.averageQuantity(for: $0) != nil
        }
        return Set(contributing.map(\.bundleIdentifier)).sorted()
    }
}

enum HealthStoreFailure {
    static func mapping<Value>(_ body: () async throws -> Value) async throws -> Value {
        do {
            return try await body()
        } catch let error as HKError {
            throw toSourceFailure(error.code)
        }
    }

    static func toSourceFailure(_ code: HKError.Code) -> HealthSourceFailure {
        AppLog.record(.healthQueryFailed, code: code.rawValue)
        return switch code {
        case .errorDatabaseInaccessible: .locked
        case .errorAuthorizationNotDetermined: .notAsked
        default: .failed
        }
    }
}
