import Foundation
import Observation
import ReceptorCore

@MainActor
@Observable
final class HealthTrends {
    enum Stage: Equatable {
        case unread
        case reading
        case read
        case failed
    }

    private(set) var period = HealthPeriod.standard
    private(set) var summaries: [HealthSummary] = []
    private(set) var stage = Stage.unread
    private(set) var week: [HealthSummary] = []
    private(set) var weekStage = Stage.unread

    @ObservationIgnored private let source: any HealthReading
    @ObservationIgnored private let isOn: @MainActor () -> Bool
    @ObservationIgnored private let buildTimes: @MainActor () -> HealthTimes

    init(
        source: any HealthReading,
        isOn: @escaping @MainActor () -> Bool,
        buildTimes: @escaping @MainActor () -> HealthTimes
    ) {
        self.source = source
        self.isOn = isOn
        self.buildTimes = buildTimes
    }

    func findSummary(_ type: HealthType) -> HealthSummary? {
        summaries.first { $0.type == type }
    }

    func select(_ period: HealthPeriod) {
        guard period != self.period else { return }
        self.period = period
        summaries = []
        stage = .unread
    }

    func readAll() async {
        await read(HealthSummaries.types)
    }

    func read(_ types: [HealthType]) async {
        let wanted = period
        await read(
            types,
            period: wanted,
            isWanted: { self.period == wanted },
            canAsk: true,
            setStage: { self.stage = $0 },
            show: { self.summaries = Self.replacing(self.summaries, type: $0, with: $1) }
        )
    }

    func readWeek() async {
        await read(
            HealthWeekText.types,
            period: .week,
            isWanted: { true },
            canAsk: false,
            setStage: { self.weekStage = $0 },
            show: { self.week = Self.replacing(self.week, type: $0, with: $1) }
        )
    }

    func clear() {
        summaries = []
        stage = .unread
        week = []
        weekStage = .unread
    }

    func clearIfOff(_ state: OwnerState) {
        guard !state.usableDeviceAbilities.contains(.health) else { return }
        clear()
    }

    private func read(
        _ types: [HealthType],
        period: HealthPeriod,
        isWanted: () -> Bool,
        canAsk: Bool,
        setStage: (Stage) -> Void,
        show: (HealthType, HealthSummary?) -> Void
    ) async {
        guard isOn() else {
            clear()
            return
        }
        setStage(.reading)
        do {
            guard try await hasAsked(canAsk: canAsk) else {
                setStage(.read)
                return
            }
            let earliest = try await source.listEarliestShared()
            let reader = HealthSummaries(source: source, time: buildTimes())
            for type in types {
                let summary = try await reader.find(type, period: period, sharedFromMs: earliest[type])
                guard canShow(isWanted) else { return }
                show(type, summary)
            }
            setStage(.read)
        } catch {
            guard canShow(isWanted) else { return }
            AppLog.record(.healthTrendsUnread)
            setStage(.failed)
        }
    }

    private func hasAsked(canAsk: Bool) async throws -> Bool {
        guard canAsk else {
            return await source.findAccess() == .asked
        }
        try await HealthAccessCheck.requireAsked(source, ownerName: AppCommandRunner.ownerName)
        return true
    }

    private func canShow(_ isWanted: () -> Bool) -> Bool {
        guard isOn() else {
            clear()
            return false
        }
        return !Task.isCancelled && isWanted()
    }

    private static func replacing(_ summaries: [HealthSummary], type: HealthType, with summary: HealthSummary?) -> [HealthSummary] {
        let found = summaries.filter { $0.type != type } + [summary].compactMap { $0 }
        return HealthSummaries.types.compactMap { wanted in found.first { $0.type == wanted } }
    }
}
