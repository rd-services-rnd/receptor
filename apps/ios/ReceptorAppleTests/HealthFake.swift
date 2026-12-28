import Foundation
import ReceptorCore
@testable import Receptor

final class HealthFake: HealthReading, HealthEntryStoring, HealthOwnerStoring, @unchecked Sendable {
    private let lock = NSLock()
    private let access: HealthAccess
    private let afterAsk: HealthAccess
    private let onAsk: @Sendable () -> Void
    private let failure: HealthSourceFailure?
    private let records: [HealthRecord]
    private let totals: [HealthQuantity: [HealthDayTotal]]
    private let saveState: HealthSaveState
    private var stored: [String: HealthEntry] = [:]
    private var known = HealthOwners.none
    private var saves = 0
    private var asks = 0
    private var reads = 0

    init(
        access: HealthAccess = .asked,
        afterAsk: HealthAccess? = nil,
        onAsk: @escaping @Sendable () -> Void = {},
        failure: HealthSourceFailure? = nil,
        records: [HealthRecord] = [],
        totals: [HealthQuantity: [HealthDayTotal]] = [:],
        saveState: HealthSaveState = .saved
    ) {
        self.saveState = saveState
        self.access = access
        self.afterAsk = afterAsk ?? access
        self.onAsk = onAsk
        self.failure = failure
        self.records = records
        self.totals = totals
    }

    static func listDays(_ value: Double, count: Int = 14) -> [HealthDayTotal] {
        let dayMs: Int64 = 86_400_000
        let todayMs = CapabilityFixture.nowMs - CapabilityFixture.nowMs % dayMs
        return (1...count).map { daysAgo in
            HealthDayTotal(
                dayStartMs: todayMs - Int64(daysAgo) * dayMs,
                sum: value,
                average: value,
                minimum: value,
                maximum: value,
                sources: ["watch"]
            )
        }
    }

    var askCount: Int {
        lock.withLock { asks }
    }

    var readCount: Int {
        lock.withLock { reads }
    }

    var saveCount: Int {
        lock.withLock { saves }
    }

    var entries: [HealthEntry] {
        lock.withLock { Array(stored.values) }
    }

    func buildChangeProvider() -> HealthChangeProvider {
        HealthChangeProvider(source: self, store: self, owners: self)
    }

    func findAccess() async -> HealthAccess {
        access
    }

    func askAccess() async -> HealthAccess {
        lock.withLock { asks += 1 }
        onAsk()
        return afterAsk
    }

    func listRecords(_ type: HealthType, range: HealthRange, limit: Int?) async throws -> [HealthRecord] {
        try requireOpen()
        lock.withLock { reads += 1 }
        return Array(records.prefix(limit ?? records.count))
    }

    func listDayTotals(_ quantity: HealthQuantity, range: HealthRange, zone: TimeZone) async throws -> [HealthDayTotal] {
        try requireOpen()
        lock.withLock { reads += 1 }
        return totals[quantity] ?? []
    }

    func listEarliestShared() async throws -> [HealthType: Int64] {
        [:]
    }

    func canSave(_ entry: HealthEntry) -> Bool {
        true
    }

    func listOwnEntries(_ type: HealthType, keys: Set<String>) async throws -> [HealthStoredEntry] {
        try requireOpen()
        return listStored(type).filter { keys.contains($0.key) }
    }

    func listOwnEntries(_ type: HealthType, range: HealthRange) async throws -> [HealthStoredEntry] {
        try requireOpen()
        return listStored(type).filter { $0.entry.startMs >= range.startMs && $0.entry.startMs < range.endMs }
    }

    func save(_ entries: [HealthStoredEntry], version: Int64) async throws -> HealthSaveState {
        lock.withLock {
            saves += 1
            for entry in entries {
                stored[entry.key] = entry.entry
            }
            return saveState
        }
    }

    func removeOlder(_ type: HealthType, keys: Set<String>, version: Int64) async -> Bool {
        true
    }

    func delete(_ type: HealthType, keys: Set<String>) async throws {
        lock.withLock { stored = stored.filter { !keys.contains($0.key) } }
    }

    func find() throws -> HealthOwners {
        lock.withLock { known }
    }

    func update(_ change: (HealthOwners) throws -> HealthOwners) throws {
        try lock.withLock { known = try change(known) }
    }

    private func listStored(_ type: HealthType) -> [HealthStoredEntry] {
        lock.withLock {
            stored.filter { $0.value.body.type == type }.map { HealthStoredEntry(key: $0.key, entry: $0.value) }
        }
    }

    private func requireOpen() throws {
        if let failure {
            throw failure
        }
    }
}
