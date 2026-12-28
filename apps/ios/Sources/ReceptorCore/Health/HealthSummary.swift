public struct HealthSummaryDay: Sendable, Equatable, Hashable {
    let day: CalendarDay
    public let startMs: Int64
    public let value: Double?
}

public enum HealthEarlier: Sendable, Equatable, Hashable {
    case average(Double, daysRecorded: Int)
    case noData
    case notShared(from: String)
}

public struct HealthSummary: Sendable, Equatable, Hashable, Identifiable {
    public let type: HealthType
    public let period: HealthPeriod
    public let days: [HealthSummaryDay]
    public let average: Double
    public let earlier: HealthEarlier

    public var id: HealthType {
        type
    }

    public var daysRecorded: Int {
        recorded.count
    }

    public var highest: HealthSummaryDay? {
        hasRange ? recorded.max { getValue($0) < getValue($1) } : nil
    }

    public var lowest: HealthSummaryDay? {
        hasRange ? recorded.min { getValue($0) < getValue($1) } : nil
    }

    public var previousAverage: Double? {
        guard case .average(let value, _) = earlier else {
            return nil
        }
        return value
    }

    public var previousDaysRecorded: Int? {
        switch earlier {
        case .average(_, let daysRecorded): daysRecorded
        case .noData: 0
        case .notShared: nil
        }
    }

    public var change: Double? {
        previousAverage.map { type.roundFigure(average - $0) }
    }

    public var isDayAverage: Bool {
        type.daily?.averageBasis == .dayAverages
    }

    public func listRuns() -> [[HealthSummaryDay]] {
        days.split { $0.value == nil }.map(Array.init)
    }

    private var recorded: [HealthSummaryDay] {
        days.filter { $0.value != nil }
    }

    private var hasRange: Bool {
        daysRecorded > 1
    }

    private func getValue(_ day: HealthSummaryDay) -> Double {
        day.value ?? 0
    }
}
