import Foundation
@testable import ReceptorCore

enum HealthFixtures {
    static let ownerName = "Alex"
    static let melbourne = TimeZone(identifier: "Australia/Melbourne")!
    static let nowMs = getMs("2026-12-22T01:00:00Z")

    static func getMs(_ text: String) -> Int64 {
        HealthTimes.toMs(ISO8601DateFormatter().date(from: text)!)
    }

    static func times(_ zone: TimeZone = melbourne, nowMs: Int64 = nowMs) -> HealthTimes {
        HealthTimes(nowMs: nowMs, zone: zone)
    }

    static func sleep(_ stage: HealthSleepStage, _ start: String, _ end: String, source: String = "watch") -> HealthRecord {
        HealthRecord(startMs: getMs(start), endMs: getMs(end), source: source, body: .sleep(stage))
    }

    static func amount(_ type: HealthType, _ value: Double, at time: String = "2026-12-21T22:00:00Z") -> HealthRecord {
        HealthRecord(startMs: getMs(time), endMs: getMs(time), source: "app", body: .amount(type, value))
    }

    static func sum(_ day: String, _ value: Double?, sources: [String] = ["watch"]) -> HealthDayTotal {
        HealthDayTotal(dayStartMs: getMs(day), sum: value, average: nil, minimum: nil, maximum: nil, sources: sources)
    }

    static func toStartMs(_ date: String) -> Int64 {
        CalendarDay.build(HealthTimes.toDate(getMs("\(date)T00:00:00Z")), zone: .gmt).toRange(in: melbourne).startMs
    }

    static func average(_ day: String, _ value: Double) -> HealthDayTotal {
        HealthDayTotal(dayStartMs: getMs(day), sum: nil, average: value, minimum: value, maximum: value, sources: ["watch"])
    }

    static func dayTotal(_ date: String, _ value: Double) -> HealthDayTotal {
        HealthDayTotal(dayStartMs: toStartMs(date), sum: value, average: nil, minimum: nil, maximum: nil, sources: ["watch"])
    }

    static func average(at date: String, _ value: Double) -> HealthDayTotal {
        HealthDayTotal(dayStartMs: toStartMs(date), sum: nil, average: value, minimum: value, maximum: value, sources: ["watch"])
    }

    static func workout(_ start: String, _ end: String, source: String = "watch") -> HealthRecord {
        let workout = HealthWorkout(activity: "running", title: nil, notes: nil, energyKcal: nil, distanceM: nil)
        return HealthRecord(startMs: getMs(start), endMs: getMs(end), source: source, body: .exercise(workout))
    }

    static func toLine(_ row: HealthRow) throws -> String {
        let fields = try row.fields.map { field in
            "\"\(field.key)\":" + String(decoding: try field.value.toJsonData(), as: UTF8.self)
        }
        return "{" + fields.joined(separator: ",") + "}"
    }
}

final class FakeHealthReading: HealthReading, @unchecked Sendable {
    var access: HealthAccess = .asked
    var answer: HealthAccess = .asked
    var failure: HealthSourceFailure?
    var records: [HealthRecord] = []
    var totals: [HealthQuantity: [HealthDayTotal]] = [:]
    var earliest: [HealthType: Int64] = [:]
    var askCount = 0
    var ranges: [HealthRange] = []

    func findAccess() async -> HealthAccess {
        access
    }

    func askAccess() async -> HealthAccess {
        askCount += 1
        return answer
    }

    func listRecords(_ type: HealthType, range: HealthRange, limit: Int?) async throws -> [HealthRecord] {
        try requireOpen()
        ranges.append(range)
        return Array(records.prefix(limit ?? .max))
    }

    func listDayTotals(_ quantity: HealthQuantity, range: HealthRange, zone: TimeZone) async throws -> [HealthDayTotal] {
        try requireOpen()
        ranges.append(range)
        return totals[quantity] ?? []
    }

    func listEarliestShared() async throws -> [HealthType: Int64] {
        earliest
    }

    private func requireOpen() throws {
        if let failure {
            throw failure
        }
    }
}

final class FakeHealthEntryStore: HealthEntryStoring, @unchecked Sendable {
    var entries: [String: HealthEntry] = [:]
    var failure: HealthSourceFailure?
    var canSave = true
    var saveCount = 0
    var deletedKeys: [String] = []
    var saveState: HealthSaveState = .saved
    var canRemoveOlder = true
    var cleanedKeys: [Set<String>] = []

    func canSave(_ entry: HealthEntry) -> Bool {
        canSave
    }

    func listOwnEntries(_ type: HealthType, keys: Set<String>) async throws -> [HealthStoredEntry] {
        try listOpen(type).filter { keys.contains($0.key) }
    }

    func listOwnEntries(_ type: HealthType, range: HealthRange) async throws -> [HealthStoredEntry] {
        try listOpen(type).filter { $0.entry.startMs >= range.startMs && $0.entry.startMs < range.endMs }
    }

    func save(_ entries: [HealthStoredEntry], version: Int64) async throws -> HealthSaveState {
        saveCount += 1
        for entry in entries {
            self.entries[entry.key] = entry.entry
        }
        return saveState
    }

    func removeOlder(_ type: HealthType, keys: Set<String>, version: Int64) async -> Bool {
        cleanedKeys.append(keys)
        return canRemoveOlder
    }

    func delete(_ type: HealthType, keys: Set<String>) async throws {
        deletedKeys += keys.sorted()
        entries = entries.filter { !keys.contains($0.key) }
    }

    private func listOpen(_ type: HealthType) throws -> [HealthStoredEntry] {
        if let failure {
            throw failure
        }
        return entries.filter { $0.value.body.type == type }.map { HealthStoredEntry(key: $0.key, entry: $0.value) }
    }
}

final class FakeHealthOwnerStore: HealthOwnerStoring, @unchecked Sendable {
    var owners = HealthOwners.none

    func find() -> HealthOwners {
        owners
    }

    func update(_ change: (HealthOwners) throws -> HealthOwners) throws {
        owners = try change(owners)
    }
}
